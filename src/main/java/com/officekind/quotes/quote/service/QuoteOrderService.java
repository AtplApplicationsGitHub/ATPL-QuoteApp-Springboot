package com.officekind.quotes.quote.service;

import com.adventsys.platform.exception.ConflictException;
import com.adventsys.platform.exception.ResourceNotFoundException;
import com.officekind.quotes.books.BooksClient;
import com.officekind.quotes.books.BooksHandoffException;
import com.officekind.quotes.books.BooksOrderRequest;
import com.officekind.quotes.books.BooksOrderResult;
import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.repository.QuoteHeaderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Accepting a quote, and handing it to Books as a sales order.
 *
 * <p><strong>The transaction boundaries are the whole design.</strong> Acceptance is committed
 * before Books is called, and what Books said is written in a second transaction afterwards. Doing
 * it in one would mean a Books failure rolls back the acceptance — so a customer who said yes, and
 * was told so, would find the quote unaccepted the next morning. It would also hold a database
 * connection open for the length of an HTTP call to another service.
 *
 * <p>The cost of splitting them is the state this is built around: a quote that is accepted and not
 * ordered. That is a real state of the world, not a bug — Books can be down, a secret can be
 * missing — and it is recorded and shown rather than hidden, with a deliberate retry to clear it.
 */
@Service
@Slf4j
public class QuoteOrderService {

    /** Statuses from which a quote may not be accepted, and why not. */
    private static final String REJECTED = "REJECTED";
    private static final String PENDING = "PENDING";
    private static final String ACCEPTED = "ACCEPTED";

    /** books_handoff_status values. */
    private static final String SENT = "SENT";
    private static final String FAILED = "FAILED";
    /**
     * Books says the quantity is already on an order, so the order exists and this service missed
     * it. Distinct from FAILED on purpose: FAILED means "try again", and retrying this can only
     * conflict again. Someone has to look in Books and reconcile.
     */
    private static final String ALREADY_ORDERED = "ALREADY_ORDERED";

    private final QuoteHeaderRepository quoteHeaderRepository;
    private final BooksClient booksClient;
    private final TransactionTemplate transactionTemplate;

    public QuoteOrderService(QuoteHeaderRepository quoteHeaderRepository,
                             BooksClient booksClient,
                             TransactionTemplate transactionTemplate) {
        this.quoteHeaderRepository = quoteHeaderRepository;
        this.booksClient = booksClient;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * The customer has agreed. Records that, then asks Books for the order.
     *
     * @return the quote as it now stands, carrying either the order number or why the hand-off
     *         failed. Never throws because Books was unavailable: the acceptance happened.
     */
    public Outcome accept(UUID quoteId, String tenantId, UUID userId) {
        QuoteHeader accepted = transactionTemplate.execute(status -> {
            QuoteHeader quote = load(quoteId, tenantId);

            if (ACCEPTED.equals(quote.getApprovalStatus())) {
                // The one-way door. Re-accepting would move acceptedAt and invite a second order.
                throw new ConflictException("QUOTE_ALREADY_ACCEPTED",
                        "This quote was already accepted on " + quote.getAcceptedAt());
            }
            if (REJECTED.equals(quote.getApprovalStatus())) {
                throw new ConflictException("QUOTE_REJECTED",
                        "This quote was rejected and cannot be accepted");
            }
            if (PENDING.equals(quote.getApprovalStatus())) {
                // Accepting now would commit the tenant to a discount its own approver has not
                // agreed to yet, which is the thing the approval step exists to prevent.
                throw new ConflictException("QUOTE_AWAITING_APPROVAL",
                        "This quote is waiting for approval and cannot be accepted yet");
            }
            if (quote.getValidUntil() != null && quote.getValidUntil().isBefore(LocalDate.now())) {
                throw new ConflictException("QUOTE_EXPIRED",
                        "This quote expired on " + quote.getValidUntil()
                                + ". Extend its validity before accepting it.");
            }

            quote.setApprovalStatus(ACCEPTED);
            quote.setAcceptedAt(LocalDateTime.now());
            quote.setAcceptedBy(userId);
            quote.setUpdatedBy(userId);
            return quoteHeaderRepository.save(quote);
        });

        return handOff(accepted.getQuoteId(), tenantId, userId);
    }

    /**
     * Tries the hand-off again for a quote that is accepted but never reached Books.
     *
     * <p>Only ever called by a person deciding to retry. Books refuses a second order for the same
     * quantity, so a replay after a success that this service failed to record comes back as
     * {@code alreadyOrdered} rather than as a duplicate order.
     */
    public Outcome retryHandOff(UUID quoteId, String tenantId, UUID userId) {
        QuoteHeader quote = transactionTemplate.execute(status -> load(quoteId, tenantId));

        if (!ACCEPTED.equals(quote.getApprovalStatus())) {
            throw new ConflictException("QUOTE_NOT_ACCEPTED",
                    "Only an accepted quote can be sent to Books");
        }
        if (quote.getBooksOrderNumber() != null) {
            throw new ConflictException("QUOTE_ALREADY_ORDERED",
                    "Books has already created order " + quote.getBooksOrderNumber()
                            + " for this quote");
        }
        if (ALREADY_ORDERED.equals(quote.getBooksHandoffStatus())) {
            // Retrying cannot succeed: Books refuses a second order for a quantity it has already
            // ordered. Someone has to find that order and attach its number to this quote.
            throw new ConflictException("QUOTE_ORDERED_IN_BOOKS",
                    "Books says this quote is already ordered, but no order number was recorded "
                            + "here. Find the order in Books before trying again.");
        }
        return handOff(quoteId, tenantId, userId);
    }

    /**
     * Asks Books for the order, outside any transaction, and records the answer in a new one.
     *
     * <p>The quote is re-read inside that second transaction rather than reusing the instance from
     * the first. The entity that came back from the accept transaction is detached by now, and
     * saving a detached copy would overwrite anything else that changed meanwhile.
     */
    private Outcome handOff(UUID quoteId, String tenantId, UUID userId) {
        QuoteHeader quote = transactionTemplate.execute(status -> {
            QuoteHeader q = load(quoteId, tenantId);
            // The request is built outside the transaction, so the lines have to be loaded inside it.
            return initialise(q);
        });

        BooksOrderRequest request = BooksOrderRequest.from(quote);
        try {
            BooksOrderResult result = booksClient.createSalesOrder(request);
            QuoteHeader saved = record(quoteId, tenantId, userId, result);
            log.info("Quote {} became Books order {}{}", quote.getQuoteRef(), result.orderNumber(),
                    result.needsFinance()
                            ? " with " + result.incompleteLines().size() + " line(s) needing finance"
                            : "");
            return new Outcome(saved, null, result.incompleteLines());
        } catch (BooksHandoffException e) {
            String status = e.isAlreadyOrdered() ? ALREADY_ORDERED : FAILED;
            QuoteHeader saved = recordFailure(quoteId, tenantId, userId, status, e.getMessage());
            if (e.isAlreadyOrdered()) {
                // Books is the system of record for ordered quantity, and it says this is spent.
                // Loud, because it means an order exists that this service has no number for.
                log.error("Quote {} is accepted and Books says it is already ordered, but this "
                        + "service holds no order number for it: {}", quote.getQuoteRef(), e.getMessage());
            } else {
                log.warn("Quote {} is accepted but not ordered: {}", quote.getQuoteRef(), e.getMessage());
            }
            return new Outcome(saved, e.getMessage(), List.of());
        }
    }

    private QuoteHeader record(UUID quoteId, String tenantId, UUID userId, BooksOrderResult result) {
        return transactionTemplate.execute(status -> {
            QuoteHeader quote = load(quoteId, tenantId);
            quote.setBooksOrderId(result.orderId());
            quote.setBooksOrderNumber(result.orderNumber());
            quote.setBooksOrderedAt(LocalDateTime.now());
            quote.setBooksIncompleteLines(result.incompleteLines().size());
            quote.setBooksHandoffStatus(SENT);
            quote.setBooksHandoffError(null);
            quote.setUpdatedBy(userId);
            return initialise(quoteHeaderRepository.save(quote));
        });
    }

    private QuoteHeader recordFailure(UUID quoteId, String tenantId, UUID userId,
                                      String handoffStatus, String reason) {
        return transactionTemplate.execute(status -> {
            QuoteHeader quote = load(quoteId, tenantId);
            quote.setBooksHandoffStatus(handoffStatus);
            quote.setBooksHandoffError(truncate(reason));
            quote.setUpdatedBy(userId);
            return initialise(quoteHeaderRepository.save(quote));
        });
    }

    /**
     * Loads the lazy collections while a session is still open.
     *
     * <p>{@code spring.jpa.open-in-view} is off, which is right — a request should not hold its
     * first database connection until the response is written. The consequence is that an entity
     * returned from a transaction is detached by the time Jackson serialises it, and touching an
     * uninitialised collection then throws {@code LazyInitializationException}. It surfaces as a
     * 500 after the work has already succeeded, which is the worst shape of failure available: the
     * order exists in Books and the caller is told the request failed. Once a collection has been
     * initialised inside the session it survives detachment, so touching it here is enough.
     */
    private static QuoteHeader initialise(QuoteHeader quote) {
        quote.getQuoteDetails().size();
        quote.getQuoteTermsConditions().size();
        return quote;
    }

    private QuoteHeader load(UUID quoteId, String tenantId) {
        return quoteHeaderRepository.findByQuoteIdAndTenantId(quoteId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", quoteId));
    }

    /** books_handoff_error is varchar(500); a long cause must not fail the write that records it. */
    private static String truncate(String reason) {
        if (reason == null) {
            return "The hand-off to Books failed";
        }
        return reason.length() <= 500 ? reason : reason.substring(0, 497) + "...";
    }

    /**
     * What happened, for the controller to turn into a response.
     *
     * @param quote           the quote as it now stands
     * @param handoffError    null when Books created the order; otherwise what to tell the person
     * @param incompleteLines the lines Books could not determine tax for
     */
    public record Outcome(QuoteHeader quote, String handoffError, List<String> incompleteLines) {

        public boolean ordered() {
            return handoffError == null;
        }
    }
}

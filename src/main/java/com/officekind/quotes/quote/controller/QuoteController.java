package com.officekind.quotes.quote.controller;

import com.adventsys.platform.dto.ApiResponse;
import com.adventsys.platform.exception.ResourceNotFoundException;
import com.officekind.quotes.config.BrevoEmailService;
import com.officekind.quotes.config.QuotesProperties;
import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.platform.PlatformClient;
import com.officekind.quotes.platform.PlatformUser;
import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.entity.QuoteTermsCondition;
import com.officekind.quotes.quote.repository.QuoteHeaderRepository;
import com.officekind.quotes.quote.service.QuoteOrderService;
import com.officekind.quotes.quote.service.QuoteService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Every method here answers with an {@link ApiResponse} envelope and catches nothing.
 *
 * <p>Both of those are changes. The previous version returned bare entities and wrapped each
 * method in {@code catch (Exception)} that printed to {@code System.err} and answered 500 — so a
 * missing quote, a bad request body and a dropped database connection were indistinguishable to
 * the caller, and the stack trace went nowhere a log aggregator would find it. Worse, several
 * methods caught {@code RuntimeException} and answered 404, which turned any bug at all into
 * "not found".
 *
 * <p>Exceptions now reach platform-core's {@code GlobalExceptionHandler}
 * (see {@code ExceptionHandlingConfig}), which maps {@code ResourceNotFoundException} to 404,
 * validation failures to 400, and anything unforeseen to a logged 500 with an error code. One
 * place decides, and the CRM UI can unwrap {@code r.data} the way it does for every other
 * OfficeKind service.
 */
@RestController
@RequestMapping("/api/quotes")
@Slf4j
// The @CrossOrigin that used to be here listed a Netlify deploy-preview URL and localhost:4200.
// CORS is one decision for the whole service now, in SecurityConfig, from quotes.cors.allowed-origins.
public class QuoteController {

    private final QuoteService quoteService;
    private final QuoteHeaderRepository quoteHeaderRepository;
    private final BrevoEmailService brevoEmailService;
    private final PlatformClient platformClient;
    private final QuotesProperties quotesProperties;
    private final SecurityHelper securityHelper;
    private final QuoteOrderService quoteOrderService;

    public QuoteController(QuoteService quoteService,
                           QuoteHeaderRepository quoteHeaderRepository,
                           BrevoEmailService brevoEmailService,
                           PlatformClient platformClient,
                           QuotesProperties quotesProperties,
                           SecurityHelper securityHelper,
                           QuoteOrderService quoteOrderService) {
        this.quoteService           = quoteService;
        this.quoteHeaderRepository  = quoteHeaderRepository;
        this.brevoEmailService      = brevoEmailService;
        this.platformClient         = platformClient;
        this.quotesProperties       = quotesProperties;
        this.securityHelper         = securityHelper;
        this.quoteOrderService      = quoteOrderService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<QuoteHeader>>> getAllQuotes() {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(ApiResponse.ok(quoteService.getAllQuotes(tenantId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<QuoteHeader>> getQuoteById(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", id));
        return ResponseEntity.ok(ApiResponse.ok(quote));
    }

    @GetMapping("/ref/{quoteRef}")
    public ResponseEntity<ApiResponse<QuoteHeader>> getQuoteByRef(@PathVariable String quoteRef) {
        String tenantId = securityHelper.getCurrentTenantId();
        QuoteHeader quote = quoteService.getQuoteByRef(quoteRef, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", quoteRef));
        return ResponseEntity.ok(ApiResponse.ok(quote));
    }

    @GetMapping("/customer/{customerId}")
    public ResponseEntity<ApiResponse<List<QuoteHeader>>> getQuotesByCustomerId(
            @PathVariable UUID customerId) {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(
                ApiResponse.ok(quoteService.getQuotesByCustomerId(customerId, tenantId)));
    }

    /** The reference the next quote would take, without consuming it. */
    @GetMapping("/next-ref")
    public ResponseEntity<ApiResponse<String>> getNextQuoteRef() {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(ApiResponse.ok(quoteService.peekNextQuoteRef(tenantId)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<QuoteHeader>> createQuote(@RequestBody QuoteHeader quoteHeader) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        QuoteHeader created = quoteService.createQuote(quoteHeader, tenantId, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<QuoteHeader>> updateQuote(@PathVariable UUID id,
                                                               @RequestBody QuoteHeader quoteHeader) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        return ResponseEntity.ok(
                ApiResponse.ok(quoteService.updateQuote(id, quoteHeader, tenantId, userId)));
    }

    @PutMapping("/{id}/terms")
    public ResponseEntity<ApiResponse<Void>> updateQuoteTerms(
            @PathVariable UUID id,
            @RequestBody List<QuoteTermsCondition> terms) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        quoteService.updateQuoteTerms(id, terms, tenantId, userId);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @Transactional
    @PutMapping("/{id}/submit")
    public ResponseEntity<ApiResponse<QuoteHeader>> submitForApproval(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> payload) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", id));

        quote.setApprovalStatus("PENDING");
        quote.setUpdatedBy(userId);
        quoteHeaderRepository.save(quote);

        notifyApprovers(quote, tenantId);
        return ResponseEntity.ok(ApiResponse.ok(quote));
    }

    @Transactional
    @PutMapping("/{id}/approve")
    public ResponseEntity<ApiResponse<QuoteHeader>> approveQuote(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> payload) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", id));

        quote.setApprovalStatus("APPROVED");
        quote.setApprovedBy(payload == null ? null : payload.get("approvedBy"));
        quote.setUpdatedBy(userId);
        quoteHeaderRepository.save(quote);

        notifyCreator(quote,
                "Quote " + quote.getQuoteRef() + " has been APPROVED",
                "<strong style='color:green'>approved</strong>",
                null);
        return ResponseEntity.ok(ApiResponse.ok(quote));
    }

    @Transactional
    @PutMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<QuoteHeader>> rejectQuote(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> payload) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Quote", id));

        String reason = payload == null ? null : payload.get("rejectionReason");
        quote.setApprovalStatus("REJECTED");
        quote.setApprovedBy(payload == null ? null : payload.get("approvedBy"));
        quote.setRejectionReason(reason);
        quote.setUpdatedBy(userId);
        quoteHeaderRepository.save(quote);

        notifyCreator(quote,
                "Quote " + quote.getQuoteRef() + " has been REJECTED",
                "<strong style='color:red'>rejected</strong>",
                reason);
        return ResponseEntity.ok(ApiResponse.ok(quote));
    }

    /**
     * The customer has agreed. Records the acceptance, then asks Books for the sales order.
     *
     * <p>Deliberately not @Transactional. {@link QuoteOrderService} commits the acceptance before
     * it calls Books, so a Books that is down cannot undo a yes the customer has already given.
     *
     * <p>Answers 200 either way, because the acceptance is the operation and it succeeded. When the
     * hand-off did not, the envelope's message says so and the quote carries
     * {@code booksHandoffStatus: FAILED} with the reason — a response that looked like a clean
     * success while no order existed is the one outcome this must never produce.
     */
    @PutMapping("/{id}/accept")
    public ResponseEntity<ApiResponse<QuoteHeader>> acceptQuote(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        return ResponseEntity.ok(describe(quoteOrderService.accept(id, tenantId, userId)));
    }

    /**
     * Tries the hand-off again for a quote that is accepted but never reached Books.
     *
     * <p>A person's decision, never automatic. Books refuses a second order for a quantity already
     * ordered, so a replay after a success this service failed to record comes back as a conflict
     * naming the existing order rather than as a duplicate.
     */
    @PostMapping("/{id}/order")
    public ResponseEntity<ApiResponse<QuoteHeader>> sendToBooks(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        return ResponseEntity.ok(describe(quoteOrderService.retryHandOff(id, tenantId, userId)));
    }

    /** Turns the outcome into an envelope whose message a salesperson can act on. */
    private static ApiResponse<QuoteHeader> describe(QuoteOrderService.Outcome outcome) {
        if (!outcome.ordered()) {
            return ApiResponse.ok(outcome.quote(),
                    "Quote accepted, but the order was not created: " + outcome.handoffError());
        }
        // A draft order has no number until Books confirms it, so the message names the order
        // only when there is a name to use. "Draft order created" is the honest wording in
        // between, and the quote page links to the order by id either way.
        String number = outcome.quote().getBooksOrderNumber();
        String order = number == null || number.isBlank() ? "Draft order" : "Order " + number;
        if (!outcome.incompleteLines().isEmpty()) {
            return ApiResponse.ok(outcome.quote(),
                    order + " created, but " + outcome.incompleteLines().size()
                            + " line(s) need a tax group before it can be confirmed: "
                            + String.join("; ", outcome.incompleteLines()));
        }
        return ApiResponse.ok(outcome.quote(), order + " created");
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteQuote(@PathVariable UUID id) {
        quoteService.deleteQuote(id, securityHelper.getCurrentTenantId());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    @PostMapping("/detail")
    public ResponseEntity<ApiResponse<QuoteDetail>> addQuoteDetail(@RequestBody QuoteDetail quoteDetail) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        QuoteDetail added = quoteService.addQuoteDetail(quoteDetail, tenantId, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(added));
    }

    @PutMapping("/detail/{slNo}")
    public ResponseEntity<ApiResponse<QuoteDetail>> updateQuoteDetail(
            @PathVariable UUID slNo,
            @RequestBody QuoteDetail quoteDetail) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();
        return ResponseEntity.ok(
                ApiResponse.ok(quoteService.updateQuoteDetail(slNo, quoteDetail, tenantId, userId)));
    }

    @DeleteMapping("/detail/{slNo}")
    public ResponseEntity<ApiResponse<Void>> deleteQuoteDetail(@PathVariable UUID slNo) {
        quoteService.deleteQuoteDetail(slNo, securityHelper.getCurrentTenantId());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    /**
     * Emails whoever holds the approver role. The old code read a local {@code app_role} row
     * literally named "Quote Approver"; the platform has a fixed set of roles and no such name, so
     * which one counts is configuration.
     *
     * <p>Failures here are logged, never thrown. This is the one place a {@code catch} is still
     * right: a quote that has been submitted has been submitted, and a notification nobody could
     * be found for must not roll that back.
     */
    private void notifyApprovers(QuoteHeader quote, String tenantId) {
        String approverRole = quotesProperties.getApproverRole();
        try {
            List<PlatformUser> approvers = platformClient.usersWithRole(approverRole);
            if (approvers.isEmpty()) {
                log.warn("Quote {} submitted, but no {} users were found to notify in tenant {}",
                        quote.getQuoteRef(), approverRole, tenantId);
                return;
            }
            for (PlatformUser approver : approvers) {
                if (approver.getEmail() == null || approver.getEmail().isBlank()) {
                    continue;
                }
                String name = displayName(approver);
                brevoEmailService.sendEmail(approver.getEmail(), name,
                        "Quote " + quote.getQuoteRef() + " submitted for approval",
                        "<p>Hi " + name + ",</p>"
                                + "<p>Quote <strong>" + quote.getQuoteRef()
                                + "</strong> has been submitted for your approval.</p>"
                                + customerAndValue(quote)
                                + "<p>Please log in to OK Quotes to review.</p>");
            }
        } catch (Exception e) {
            log.warn("Quote {} submitted, but the {} notification failed: {}",
                    quote.getQuoteRef(), approverRole, e.getMessage());
        }
    }

    /** Tells the salesperson what happened to their quote. Logged on failure, never thrown. */
    private void notifyCreator(QuoteHeader quote, String subject, String verdictHtml, String reason) {
        if (quote.getCreatedBy() == null) {
            return;
        }
        try {
            platformClient.getUser(quote.getCreatedBy()).ifPresent(creator -> {
                if (creator.getEmail() == null || creator.getEmail().isBlank()) {
                    return;
                }
                String name = displayName(creator);
                String body = "<p>Hi " + name + ",</p>"
                        + "<p>Your quote <strong>" + quote.getQuoteRef() + "</strong> has been "
                        + verdictHtml + ".</p>"
                        + (reason != null && !reason.isBlank() ? "<p>Reason: " + reason + "</p>" : "")
                        + customerAndValue(quote);
                brevoEmailService.sendEmail(creator.getEmail(), name, subject, body);
            });
        } catch (Exception e) {
            log.warn("Quote {} updated, but notifying its author failed: {}",
                    quote.getQuoteRef(), e.getMessage());
        }
    }

    private static String customerAndValue(QuoteHeader quote) {
        return "<p>Customer: "
                + (quote.getCustomerName() != null ? quote.getCustomerName() : "—") + "<br>"
                + "Total Value: " + quote.getCurrency() + " " + quote.getTotalValue() + "</p>";
    }

    /** Platform users have a display name; fall back to something addressable rather than "null". */
    private static String displayName(PlatformUser user) {
        return (user.getDisplayName() != null && !user.getDisplayName().isBlank())
                ? user.getDisplayName()
                : "there";
    }
}

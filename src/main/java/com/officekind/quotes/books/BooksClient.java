package com.officekind.quotes.books;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.officekind.quotes.config.BooksProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Hands an accepted quote to Books, which turns it into a DRAFT sales order.
 *
 * <p>An order, not an invoice. Books' older {@code /quotes/convert-to-invoice} endpoint built an
 * invoice with an empty line list, and an invoice is the first document in the chain that posts to
 * the ledger — creating one the moment a customer says yes puts revenue in the books before anyone
 * has delivered anything. The order is the document that belongs here, and billing follows its
 * ordinary path afterwards.
 *
 * <p>Nothing here retries. A hand-off that fails leaves the quote accepted and visibly un-ordered,
 * and someone decides to try again; a client that quietly retried a call which may already have
 * created an order is how a customer ends up with two.
 */
@Component
@Slf4j
public class BooksClient {

    /** Books' own name for the conflict it raises when a quote's quantity is already ordered. */
    private static final String ALREADY_ORDERED = "QUOTE_ALREADY_ORDERED";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final QuoteWebhookSigner signer;
    private final BooksProperties booksProperties;

    public BooksClient(RestTemplate restTemplate,
                       ObjectMapper objectMapper,
                       QuoteWebhookSigner signer,
                       BooksProperties booksProperties) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.signer = signer;
        this.booksProperties = booksProperties;
    }

    /**
     * Creates the sales order for this quote.
     *
     * @throws BooksHandoffException with a message meant for a salesperson, and
     *                               {@code alreadyOrdered} set when Books refused because the
     *                               quantity is already on an order.
     */
    public BooksOrderResult createSalesOrder(BooksOrderRequest request) {
        if (request.getLines().isEmpty()) {
            // Books rejects this too, but there is no sense spending a round trip and an entry in
            // its log to be told something we can see from here.
            throw new BooksHandoffException("This quote has no lines, so there is nothing to order", false);
        }

        String url = booksProperties.getService().getUrl() + "/api/v1/books/sales-orders/from-quote";
        String body = serialize(request);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Webhook-Timestamp", timestamp);
        headers.set("X-Webhook-Signature", signer.sign(
                booksProperties.getQuoteWebhookSecret(),
                canonicalTenantId(request.getTenantId()),
                timestamp,
                request.signedPayload()));

        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
            return parse(response.getBody(), request.getQuoteNumber());
        } catch (HttpClientErrorException.Conflict e) {
            String message = messageFrom(e.getResponseBodyAsString());
            throw new BooksHandoffException(
                    message != null ? message : "Books has already created an order for this quote",
                    isAlreadyOrdered(e.getResponseBodyAsString()));
        } catch (HttpClientErrorException.Unauthorized e) {
            // Almost always the shared secret or a clock: Books allows five minutes of skew.
            log.error("Books rejected the hand-off signature for quote {}. Check that "
                    + "books.quote-webhook-secret matches Books' QUOTE_WEBHOOK_SECRET and that the "
                    + "two hosts' clocks agree to within five minutes.", request.getQuoteNumber());
            throw new BooksHandoffException(
                    "Books would not accept this service's credentials. An administrator needs to "
                            + "check the shared secret between OK Quotes and Books.", false);
        } catch (HttpClientErrorException e) {
            String message = messageFrom(e.getResponseBodyAsString());
            log.warn("Books refused the hand-off for quote {}: {} {}",
                    request.getQuoteNumber(), e.getStatusCode(), e.getResponseBodyAsString());
            throw new BooksHandoffException(
                    message != null ? message : "Books refused this quote: " + e.getStatusCode(), false);
        } catch (ResourceAccessException e) {
            log.warn("Could not reach Books at {} for quote {}: {}",
                    url, request.getQuoteNumber(), e.getMessage());
            throw new BooksHandoffException(
                    "Books could not be reached. The quote is accepted; the order can be created "
                            + "once Books is available.", e);
        } catch (HttpServerErrorException e) {
            log.warn("Books failed on the hand-off for quote {}: {} {}",
                    request.getQuoteNumber(), e.getStatusCode(), e.getResponseBodyAsString());
            throw new BooksHandoffException(
                    "Books failed while creating the order. The quote is accepted; the order can be "
                            + "created once that is resolved.", e);
        }
    }

    /**
     * Books' tenant id is a UUID, and the signature covers its canonical text. Sending
     * {@code 7F3A...} where Books verifies {@code 7f3a...} is a 401 that looks like a wrong secret,
     * so the id is normalised here rather than trusted to arrive in the right case.
     *
     * <p>A tenant id that is not a UUID cannot be signed for Books at all; that is a configuration
     * problem in the platform, and saying so is better than sending something Books will reject.
     */
    private static String canonicalTenantId(String tenantId) {
        try {
            return UUID.fromString(tenantId.trim()).toString();
        } catch (IllegalArgumentException e) {
            throw new BooksHandoffException(
                    "This tenant's id is not in the form Books expects, so the order cannot be "
                            + "created. An administrator needs to look at the tenant's setup.", false);
        }
    }

    private String serialize(BooksOrderRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (Exception e) {
            throw new BooksHandoffException("The quote could not be prepared for Books", e);
        }
    }

    /**
     * Reads the order out of Books' reply, tolerantly.
     *
     * <p>Deliberately not a typed response class. The exact field names on Books' side can still
     * move; what matters is that an order came back identified, and that an unidentified one is a
     * failure rather than a quote marked ordered with nothing to show. {@code incompleteLines} is
     * read as either strings or objects with a description, for the same reason.
     *
     * <p>The <strong>id</strong> is what must be present, not the number. Books draws a sales
     * order's number when the order is confirmed — gap-free numbering cannot hand one out to a
     * draft that might be deleted — so the draft this endpoint creates has no number yet, by
     * design. An earlier version of this client required one and would have failed every hand-off.
     */
    private BooksOrderResult parse(String responseBody, String quoteNumber) {
        if (responseBody == null || responseBody.isBlank()) {
            throw new BooksHandoffException("Books accepted the quote but said nothing about the order", false);
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode data = root.has("data") ? root.get("data") : root;

            // Books nests the order under "order" alongside "incompleteLines"; older shapes put the
            // order's fields at the top of data. Both are read, so the two services can be
            // deployed in either order.
            JsonNode order = data.has("order") ? data.get("order") : data;

            UUID orderId = uuid(text(order, "id"), quoteNumber);
            if (orderId == null) {
                log.warn("Books replied to the hand-off for quote {} without an order id: {}",
                        quoteNumber, responseBody);
                throw new BooksHandoffException(
                        "Books accepted the quote but did not say which order it created", false);
            }

            // Null until someone confirms the order in Books. Not an error.
            String orderNumber = text(order, "orderNumber");

            return new BooksOrderResult(orderId, orderNumber, incompleteLines(data));
        } catch (BooksHandoffException e) {
            throw e;
        } catch (Exception e) {
            throw new BooksHandoffException("Books' reply could not be read", e);
        }
    }

    private static List<String> incompleteLines(JsonNode data) {
        JsonNode node = data.get("incompleteLines");
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (JsonNode entry : node) {
            if (entry.isTextual()) {
                lines.add(entry.asText());
            } else {
                String description = text(entry, "description");
                lines.add(description != null ? description : entry.toString());
            }
        }
        return List.copyOf(lines);
    }

    /** The human-readable part of a Books error, if its reply carries one. */
    private String messageFrom(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonNode error = objectMapper.readTree(responseBody).get("error");
            return error == null ? null : text(error, "message");
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isAlreadyOrdered(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return false;
        }
        try {
            JsonNode error = objectMapper.readTree(responseBody).get("error");
            return error != null && ALREADY_ORDERED.equals(text(error, "code"));
        } catch (Exception e) {
            return false;
        }
    }

    private static UUID uuid(String value, String quoteNumber) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            log.warn("Books returned an order id that is not a UUID for quote {}: {}", quoteNumber, value);
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }
}

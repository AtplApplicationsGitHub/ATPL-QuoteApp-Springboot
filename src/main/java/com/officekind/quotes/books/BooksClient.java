package com.officekind.quotes.books;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.officekind.quotes.config.BooksProperties;
import com.officekind.quotes.plugin.PluginCallSigner;
import com.officekind.quotes.plugin.PluginSecretStore;
import com.officekind.quotes.plugin.PluginSecretUnavailableException;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

    /**
     * Platform's name for a signature made with a key it has since retired.
     *
     * <p>The one refusal worth retrying. A rotation is not announced to the plugin, so a long-lived
     * process keeps signing with the key it fetched until a call comes back like this; the held
     * secret is then known-stale, and one re-fetch fixes it. Any other 401 means the credentials
     * or the canonical string are wrong, and retrying would just fail twice.
     */
    private static final String UNKNOWN_KEY = "UNKNOWN_KEY";

    /** Books' name for "this server now requires registry signing" (its verify-mode is registry). */
    private static final String SIGNATURE_REQUIRED = "PLUGIN_SIGNATURE_REQUIRED";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final QuoteWebhookSigner signer;
    private final BooksProperties booksProperties;
    private final PluginCallSigner pluginSigner;
    private final PluginSecretStore secrets;

    public BooksClient(RestTemplate restTemplate,
                       ObjectMapper objectMapper,
                       QuoteWebhookSigner signer,
                       BooksProperties booksProperties,
                       PluginCallSigner pluginSigner,
                       PluginSecretStore secrets) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.signer = signer;
        this.booksProperties = booksProperties;
        this.pluginSigner = pluginSigner;
        this.secrets = secrets;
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

        String tenantId = canonicalTenantId(request.getTenantId());
        String body = serialize(request);

        // The bytes that will be sent, hashed into the v2 signature. Serialised once and reused:
        // signing one rendering of this object and sending another is the whole failure mode.
        byte[] rawBody = body.getBytes(StandardCharsets.UTF_8);

        try {
            return send(request, tenantId, body, rawBody, false);
        } catch (RotatedKeyException e) {
            // The one refusal worth a second attempt, and exactly once: the key we held has been
            // retired, so a freshly fetched one should work. A loop here would hammer Platform on
            // a genuinely wrong secret.
            log.info("Books refused the hand-off for quote {} with {}; re-fetching this tenant's "
                    + "signing secret and trying once more", request.getQuoteNumber(), UNKNOWN_KEY);
            secrets.forget(tenantId);
            return send(request, tenantId, body, rawBody, true);
        }
    }

    /**
     * One attempt at the call.
     *
     * @param retrying true on the second attempt, so a rotated key cannot send us round again
     */
    private BooksOrderResult send(BooksOrderRequest request, String tenantId, String body,
                                  byte[] rawBody, boolean retrying) {
        String path = "/api/v1/books/sales-orders/from-quote";
        String url = booksProperties.getService().getUrl() + path;

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.putAll(authHeaders(request, tenantId, path, rawBody));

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
            throw unauthorized(e, request, retrying);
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

    /** Signals the one 401 worth retrying, so {@code createSalesOrder} can re-fetch and try again. */
    private static final class RotatedKeyException extends RuntimeException {
        RotatedKeyException() {
            super(null, null, false, false);
        }
    }

    /**
     * Which credentials go on the call: the registry's v2 signature where this deployment is a
     * registered plugin, the shared-secret v1 signature otherwise.
     *
     * <p>Not a mode anyone sets. Signing v2 requires a per-tenant secret, and the only way to hold
     * one is to fetch it with the registry credentials — so the configuration decides, and a flag
     * could only ever contradict it. Choosing v1 here is not a downgrade: Books decides what it
     * accepts, and its {@code verify-mode} is what gates the call.
     *
     * <p>A tenant with no enabled install falls back to v1 rather than failing. During the
     * cross-over that is the normal state for every tenant that has not installed the plugin yet,
     * and refusing them would break working hand-offs to buy nothing — Books refuses them itself
     * once its mode is {@code registry}, which is where that decision belongs.
     */
    private HttpHeaders authHeaders(BooksOrderRequest request, String tenantId, String path,
                                    byte[] rawBody) {
        if (pluginSigner.canSignV2()) {
            try {
                Optional<HttpHeaders> signed = pluginSigner.sign(tenantId, "POST", path, rawBody);
                if (signed.isPresent()) {
                    return signed.get();
                }
                log.info("Tenant {} has no enabled install of the quotes plugin; signing the "
                        + "hand-off with the shared secret instead", tenantId);
            } catch (PluginSecretUnavailableException e) {
                // Retriable, and said as such: the quote stays accepted and un-ordered rather than
                // being marked permanently failed because Platform was briefly away.
                log.warn("Could not sign the hand-off for quote {} as a registry plugin: {}",
                        request.getQuoteNumber(), e.getMessage());
                throw new BooksHandoffException(
                        "The order could not be created because this service could not get its "
                                + "signing credentials. The quote is accepted; try again shortly.", e);
            }
        }
        return legacyHeaders(request, tenantId);
    }

    /** The v1 per-tenant signature, which Books verifies while its verify-mode allows it. */
    private HttpHeaders legacyHeaders(BooksOrderRequest request, String tenantId) {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Webhook-Timestamp", timestamp);
        headers.set("X-Webhook-Signature", signer.sign(
                booksProperties.getQuoteWebhookSecret(), tenantId, timestamp, request.signedPayload()));
        return headers;
    }

    /**
     * A 401 from Books, read for the one case worth retrying.
     *
     * <p>{@code UNKNOWN_KEY} means the secret this process holds was rotated and retired while it
     * held it — a rotation is not announced to the plugin, so the first sign of it is this. Every
     * other 401 means the credentials or the canonical string are wrong, and a second attempt would
     * fail the same way.
     */
    private RuntimeException unauthorized(HttpClientErrorException.Unauthorized e,
                                          BooksOrderRequest request, boolean retrying) {
        String code = codeFrom(e.getResponseBodyAsString());
        if (!retrying && UNKNOWN_KEY.equals(code)) {
            return new RotatedKeyException();
        }
        if (SIGNATURE_REQUIRED.equals(code)) {
            log.error("Books now requires plugin registry signatures, but this service is signing "
                    + "with the shared secret. Set plugin.platform-url, plugin.token-uri and "
                    + "plugin.client-secret, and make sure this tenant has installed '{}'.",
                    "ok-quotes");
            return new BooksHandoffException(
                    "Books no longer accepts this service's credentials. An administrator needs to "
                            + "finish setting up the quotes plugin.", false);
        }
        log.error("Books rejected the hand-off signature for quote {} ({}). If signing with the "
                        + "shared secret, check books.quote-webhook-secret against Books' "
                        + "QUOTE_WEBHOOK_SECRET and that the two hosts' clocks agree to within five "
                        + "minutes.", request.getQuoteNumber(), code == null ? "no code" : code);
        return new BooksHandoffException(
                "Books would not accept this service's credentials. An administrator needs to "
                        + "check how OK Quotes authenticates to Books.", false);
    }

    /** The machine-readable code out of a Books error body, if there is one. */
    private String codeFrom(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonNode error = objectMapper.readTree(responseBody).get("error");
            return error == null ? null : text(error, "code");
        } catch (Exception ex) {
            return null;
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

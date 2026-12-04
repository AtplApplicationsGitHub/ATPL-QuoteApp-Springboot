package com.officekind.quotes.books;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * Signs the hand-off to Books, the way Books' {@code QuoteWebhookGuard} verifies it.
 *
 * <p>The Books endpoint is not behind a JWT filter, because the caller is this service rather than
 * a logged-in person. It is authenticated instead by a per-tenant signature, and the tenant is part
 * of what is signed rather than just a field in the body a caller picks:
 *
 * <ul>
 *   <li>each tenant's key is {@code HMAC-SHA256(masterSecret, "quote-webhook|" + tenantId)}, so a
 *       key issued for one tenant is useless against another and the master secret never travels;</li>
 *   <li>the signature is {@code HMAC-SHA256(tenantKey, timestamp + "\n" + payload)}, sent as hex in
 *       {@code X-Webhook-Signature} with the epoch seconds in {@code X-Webhook-Timestamp};</li>
 *   <li>Books rejects a timestamp more than five minutes from its own clock, so the two hosts have
 *       to agree on the time to within that.</li>
 * </ul>
 *
 * <p>Both sides compute this independently from the same written rule, which is a contract that can
 * drift. It is also a contract that fails loudly — a mismatch is a 401 on the first call, not a
 * wrong number later — and the one thing that could make it fail quietly is number formatting, so
 * {@link BooksOrderRequest#signedPayload()} pins that explicitly.
 */
@Component
public class QuoteWebhookSigner {

    private static final String HMAC = "HmacSHA256";

    /** The key Books derives for this tenant. Same expression as its {@code tenantKey}. */
    private String tenantKey(String masterSecret, String tenantId) {
        return hmac(masterSecret.getBytes(StandardCharsets.UTF_8), "quote-webhook|" + tenantId);
    }

    /**
     * The hex signature for {@code payload} at {@code timestamp}.
     *
     * @throws IllegalStateException if no master secret is configured — the hand-off fails closed
     *                               rather than sending an unsigned request that Books would
     *                               reject anyway, so the error names the real cause.
     */
    public String sign(String masterSecret, String tenantId, String timestamp, String payload) {
        if (!StringUtils.hasText(masterSecret)) {
            throw new IllegalStateException(
                    "books.quote-webhook-secret is not configured; the hand-off to Books cannot be signed");
        }
        return hmac(tenantKey(masterSecret, tenantId).getBytes(StandardCharsets.UTF_8),
                timestamp + "\n" + payload);
    }

    private static String hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key, HMAC));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}

package com.officekind.quotes.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Settings under {@code books.*} — where Books is, and how this service proves who it is. */
@Component
@ConfigurationProperties(prefix = "books")
@Getter
@Setter
public class BooksProperties {

    private Service service = new Service();

    /**
     * The master secret the per-tenant webhook keys are derived from. Must be byte-identical to
     * Books' {@code QUOTE_WEBHOOK_SECRET}: each tenant's key is
     * {@code HMAC-SHA256(secret, "quote-webhook|" + tenantId)}, computed independently on both
     * sides, so a mismatch is a 401 on the first hand-off.
     *
     * <p>No default. An empty secret does not mean "unsigned", it means the hand-off fails with a
     * message naming the missing configuration — Books rejects unsigned calls anyway, and a 401
     * from the far side is a worse way to learn this than an error that says what is unset.
     */
    private String quoteWebhookSecret = "";

    @Getter
    @Setter
    public static class Service {
        private String url = "http://localhost:8100";
    }
}

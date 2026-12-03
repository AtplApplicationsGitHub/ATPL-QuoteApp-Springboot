package com.officekind.quotes.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Settings under {@code app.*}. */
@Component
@ConfigurationProperties(prefix = "app")
@Getter
@Setter
public class AppProperties {

    private Jwt jwt = new Jwt();

    @Getter
    @Setter
    public static class Jwt {
        /**
         * The secret platform-service signs with. OK Quotes only ever verifies: it has no login
         * endpoint and mints no tokens. Deliberately has no default, so a misconfigured deployment
         * fails at the first request rather than accepting tokens signed with a guessable key.
         */
        private String secret;
    }
}

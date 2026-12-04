package com.officekind.quotes.plugin;

import com.officekind.quotes.config.PluginRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * OK Quotes' own login, as a registered plugin rather than as a user
 * (openspec: add-plugin-registry, task 4.4).
 *
 * <p>Client credentials for the {@code ok-quotes-service} client, which Platform maps to exactly
 * one plugin id. The user's token cannot be used here: the secret endpoint hands out the means to
 * sign as a plugin, and a salesperson's token must not be able to ask for that.
 *
 * <p>Cached until shortly before expiry. Same shape as Books' {@code PlatformServiceToken}
 * deliberately — two services doing the same OAuth dance differently is two things to debug.
 */
@Slf4j
@Component
public class PluginServiceToken {

    /** Refreshed this long before expiry, so a token never expires in flight. */
    private static final long SKEW_SECONDS = 30;

    private final PluginRegistryProperties props;
    private final RestTemplate http;
    private final Clock clock;

    private String token;
    private Instant expiresAt = Instant.EPOCH;

    public PluginServiceToken(PluginRegistryProperties props) {
        this(props, new RestTemplate(), Clock.systemUTC());
    }

    PluginServiceToken(PluginRegistryProperties props, RestTemplate http, Clock clock) {
        this.props = props;
        this.http = http;
        this.clock = clock;
    }

    /** A valid access token, fetched or from cache. Throws when Keycloak refuses or is unreachable. */
    public synchronized String token() {
        Instant now = clock.instant();
        if (token != null && now.isBefore(expiresAt)) {
            return token;
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        headers.setBasicAuth(props.getClientId(), props.getClientSecret());
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");

        Map<?, ?> body = http.postForObject(props.getTokenUri(), new HttpEntity<>(form, headers), Map.class);
        if (body == null || !(body.get("access_token") instanceof String accessToken)) {
            throw new IllegalStateException(
                    "Keycloak returned no access_token for " + props.getClientId());
        }
        token = accessToken;
        long ttl = body.get("expires_in") instanceof Number n ? n.longValue() : 60;
        expiresAt = now.plusSeconds(Math.max(0, ttl - SKEW_SECONDS));
        log.debug("plugin service token for {} valid {}s", props.getClientId(), ttl);
        return token;
    }

    /** Drops the cached token, so the next call fetches a fresh one. */
    public synchronized void invalidate() {
        token = null;
        expiresAt = Instant.EPOCH;
    }
}

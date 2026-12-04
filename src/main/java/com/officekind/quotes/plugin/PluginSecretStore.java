package com.officekind.quotes.plugin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.officekind.quotes.config.PluginRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * This plugin's signing secret for a tenant, fetched from Platform and remembered
 * (openspec: add-plugin-registry, task 4.4).
 *
 * <p>Cached per tenant because a secret changes only when an admin rotates it, and fetching one per
 * hand-off would put a Keycloak round trip and a Platform round trip in front of every accepted
 * quote. The cache is the reason {@link #forget} exists: when Books answers {@code UNKNOWN_KEY} the
 * held secret is a retired one, and that is the signal to go and look again.
 *
 * <p>Platform returns the ACTIVE secret and, during a rotation overlap, the PREVIOUS one. Only the
 * active one is used — the previous exists so that a plugin still holding it is not cut off
 * mid-rotation, which is a reason to accept it on the verifying side, not to sign with it here.
 */
@Slf4j
@Component
public class PluginSecretStore {

    /** What Platform issued: which key, and the secret to sign with. */
    public record Secret(String keyId, String value) {
    }

    private final PluginRegistryProperties props;
    private final PluginServiceToken serviceToken;
    private final RestTemplate http;
    private final ObjectMapper objectMapper;

    /** Per tenant. Small and long-lived: one entry per tenant that has installed the plugin. */
    private final Map<String, Secret> cache = new ConcurrentHashMap<>();

    public PluginSecretStore(PluginRegistryProperties props, PluginServiceToken serviceToken,
                             RestTemplate http, ObjectMapper objectMapper) {
        this.props = props;
        this.serviceToken = serviceToken;
        this.http = http;
        this.objectMapper = objectMapper;
    }

    /**
     * The active secret for {@code tenantId}.
     *
     * @return empty when this tenant has not installed the plugin, or the install is disabled —
     *         Platform answers 404 for both, on purpose, so a plugin cannot learn which
     * @throws PluginSecretUnavailableException when Platform or Keycloak could not be reached, or
     *         answered something unusable. Distinct from "not installed", because one means stop
     *         and the other means try again.
     */
    public Optional<Secret> activeSecret(String tenantId) {
        Secret cached = cache.get(tenantId);
        if (cached != null) {
            return Optional.of(cached);
        }
        return fetch(tenantId);
    }

    /**
     * Drops what is held for a tenant, so the next signature uses a freshly fetched key.
     *
     * <p>Called when a signed call came back {@code UNKNOWN_KEY}: the secret was rotated and
     * retired while this process held it. Nothing else invalidates the cache, because nothing else
     * can tell that it is stale — a rotation is not announced to the plugin.
     */
    public void forget(String tenantId) {
        if (cache.remove(tenantId) != null) {
            log.info("Forgot the cached signing secret for tenant {}; it will be fetched again", tenantId);
        }
    }

    private Optional<Secret> fetch(String tenantId) {
        String url = props.getPlatformUrl() + "/api/v1/internal/plugins/" + props.getId()
                + "/tenants/" + tenantId + "/secret";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(serviceToken.token());

        try {
            ResponseEntity<String> response = http.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            Optional<Secret> active = parseActive(response.getBody());
            active.ifPresent(secret -> {
                cache.put(tenantId, secret);
                log.info("Fetched signing secret {} for tenant {}", secret.keyId(), tenantId);
            });
            if (active.isEmpty()) {
                // A 200 with no active secret should not happen: an install always has one. Treated
                // as unavailable rather than "not installed", because guessing which it is would
                // either strand a tenant or retry forever.
                throw new PluginSecretUnavailableException(
                        "Platform returned no active signing secret for tenant " + tenantId);
            }
            return active;
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("Tenant {} has no enabled install of {}, so nothing can be signed for it",
                    tenantId, props.getId());
            return Optional.empty();
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            // The service client's own credentials, not the tenant's problem. Drop the token in
            // case it was merely stale, and let the caller decide whether to retry.
            serviceToken.invalidate();
            throw new PluginSecretUnavailableException(
                    "Platform refused this plugin's own credentials (" + e.getStatusCode()
                            + "). Check plugin.client-id and plugin.client-secret.", e);
        } catch (ResourceAccessException | HttpClientErrorException e) {
            throw new PluginSecretUnavailableException(
                    "Could not read this plugin's signing secret from Platform: " + e.getMessage(), e);
        }
    }

    /** The ACTIVE entry out of Platform's list, ignoring any PREVIOUS one. */
    private Optional<Secret> parseActive(String body) {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode data = root.has("data") ? root.get("data") : root;
            if (!data.isArray()) {
                return Optional.empty();
            }
            for (JsonNode entry : data) {
                if ("ACTIVE".equalsIgnoreCase(text(entry, "status"))) {
                    String keyId = text(entry, "keyId");
                    String secret = text(entry, "secret");
                    if (keyId != null && secret != null) {
                        return Optional.of(new Secret(keyId, secret));
                    }
                }
            }
            return Optional.empty();
        } catch (Exception e) {
            throw new PluginSecretUnavailableException("Platform's secret reply could not be read", e);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }
}

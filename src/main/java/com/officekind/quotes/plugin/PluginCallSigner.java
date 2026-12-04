package com.officekind.quotes.plugin;

import com.adventsys.platform.plugincall.PluginSignatureV2;
import com.officekind.quotes.config.PluginRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Signs a call to Books as a registered plugin (openspec: add-plugin-registry, task 4.4).
 *
 * <p>The scheme itself comes from platform-core's {@link PluginSignatureV2} rather than being
 * written again here. Two implementations of one canonical string is two chances to get it wrong,
 * and a disagreement on a single byte is a 401 that looks exactly like a wrong secret — which is
 * the afternoon v1 cost us. The shared vectors in that library are what both sides test against.
 */
@Slf4j
@Component
public class PluginCallSigner {

    public static final String PLUGIN_ID = "X-Plugin-Id";
    public static final String KEY_ID = "X-Plugin-Key-Id";
    public static final String TIMESTAMP = "X-Plugin-Timestamp";
    public static final String SIGNATURE = "X-Plugin-Signature";

    private final PluginRegistryProperties props;
    private final PluginSecretStore secrets;
    private final Clock clock;

    public PluginCallSigner(PluginRegistryProperties props, PluginSecretStore secrets) {
        this(props, secrets, Clock.systemUTC());
    }

    PluginCallSigner(PluginRegistryProperties props, PluginSecretStore secrets, Clock clock) {
        this.props = props;
        this.secrets = secrets;
        this.clock = clock;
    }

    /** Which scheme this deployment will use, said once at startup rather than guessed from a 401. */
    @EventListener(ApplicationReadyEvent.class)
    public void reportScheme() {
        if (props.isConfigured()) {
            log.info("[plugin] signing calls to Books as registry plugin '{}' (v2)", props.getId());
        } else {
            log.info("[plugin] plugin.* is not configured, so calls to Books are signed with the "
                    + "shared quote-webhook secret (v1). Set plugin.platform-url, plugin.token-uri "
                    + "and plugin.client-secret to move to the registry.");
        }
    }

    public boolean canSignV2() {
        return props.isConfigured();
    }

    /**
     * The four headers Books' guard reads, or empty when this tenant has no enabled install.
     *
     * @param rawBody the bytes that will actually be sent. The signature covers their SHA-256, so
     *                anything that re-serialises the body after this point breaks it.
     * @throws PluginSecretUnavailableException when the secret could not be fetched
     */
    public Optional<HttpHeaders> sign(String tenantId, String method, String path, byte[] rawBody) {
        Optional<PluginSecretStore.Secret> secret = secrets.activeSecret(tenantId);
        if (secret.isEmpty()) {
            return Optional.empty();
        }
        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        String signature = PluginSignatureV2.sign(secret.get().value(), timestamp, tenantId,
                props.getId(), method, path, rawBody);

        HttpHeaders headers = new HttpHeaders();
        headers.set(PLUGIN_ID, props.getId());
        headers.set(KEY_ID, secret.get().keyId());
        headers.set(TIMESTAMP, timestamp);
        headers.set(SIGNATURE, signature);
        return Optional.of(headers);
    }

    /** The clock this signs against, so a caller can say how long a signature stays valid. */
    public Instant now() {
        return clock.instant();
    }
}

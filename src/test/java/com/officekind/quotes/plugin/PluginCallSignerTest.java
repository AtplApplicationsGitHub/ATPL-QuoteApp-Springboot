package com.officekind.quotes.plugin;

import com.adventsys.platform.plugincall.PluginSignatureV2;
import com.officekind.quotes.config.PluginRegistryProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The headers Books' guard reads, and what they are computed over (add-plugin-registry 4.4). */
class PluginCallSignerTest {

    private static final Instant NOW = Instant.parse("2026-12-04T09:00:00Z");
    private static final String TENANT = "11111111-1111-1111-1111-111111111111";
    private static final String PATH = "/api/v1/books/sales-orders/from-quote";
    private static final byte[] BODY = "{\"quoteNumber\":\"Q-1\"}".getBytes(StandardCharsets.UTF_8);

    /** Hands back a fixed secret, or none, without any HTTP. */
    private static final class StubStore extends PluginSecretStore {
        Optional<Secret> secret = Optional.of(new Secret("k_0011aabb", "shared-secret"));
        RuntimeException boom;

        StubStore(PluginRegistryProperties props) {
            super(props, null, null, null);
        }

        @Override
        public Optional<Secret> activeSecret(String tenantId) {
            if (boom != null) {
                throw boom;
            }
            return secret;
        }
    }

    private final PluginRegistryProperties props = new PluginRegistryProperties();
    private final StubStore store = new StubStore(props);
    private final PluginCallSigner signer =
            new PluginCallSigner(props, store, Clock.fixed(NOW, ZoneOffset.UTC));

    private void configure() {
        props.setPlatformUrl("http://platform:8090");
        props.setTokenUri("http://keycloak/token");
        props.setClientSecret("s3cret");
    }

    @Test
    void signsTheHeadersAVerifierWouldRecompute() {
        configure();
        HttpHeaders headers = signer.sign(TENANT, "POST", PATH, BODY).orElseThrow();

        assertThat(headers.getFirst(PluginCallSigner.PLUGIN_ID)).isEqualTo("ok-quotes");
        assertThat(headers.getFirst(PluginCallSigner.KEY_ID)).isEqualTo("k_0011aabb");
        assertThat(headers.getFirst(PluginCallSigner.TIMESTAMP))
                .isEqualTo(String.valueOf(NOW.getEpochSecond()));

        // Recomputed the way the far side will, from the same library.
        assertThat(headers.getFirst(PluginCallSigner.SIGNATURE)).isEqualTo(
                PluginSignatureV2.sign("shared-secret", String.valueOf(NOW.getEpochSecond()),
                        TENANT, "ok-quotes", "POST", PATH, BODY));
    }

    /** Each of these is part of what is signed, so changing one must change the signature. */
    @Test
    void theSignatureCoversTheBodyThePathTheMethodTheTenantAndThePluginId() {
        configure();
        String base = signer.sign(TENANT, "POST", PATH, BODY).orElseThrow()
                .getFirst(PluginCallSigner.SIGNATURE);

        assertThat(signer.sign(TENANT, "POST", PATH, "{}".getBytes(StandardCharsets.UTF_8))
                .orElseThrow().getFirst(PluginCallSigner.SIGNATURE)).isNotEqualTo(base);
        assertThat(signer.sign(TENANT, "POST", "/api/v1/books/elsewhere", BODY)
                .orElseThrow().getFirst(PluginCallSigner.SIGNATURE)).isNotEqualTo(base);
        assertThat(signer.sign(TENANT, "PUT", PATH, BODY)
                .orElseThrow().getFirst(PluginCallSigner.SIGNATURE)).isNotEqualTo(base);
        assertThat(signer.sign("22222222-2222-2222-2222-222222222222", "POST", PATH, BODY)
                .orElseThrow().getFirst(PluginCallSigner.SIGNATURE)).isNotEqualTo(base);

        props.setId("someone-else");
        assertThat(signer.sign(TENANT, "POST", PATH, BODY)
                .orElseThrow().getFirst(PluginCallSigner.SIGNATURE)).isNotEqualTo(base);
    }

    @Test
    void aTenantWithNoInstallSignsNothing() {
        configure();
        store.secret = Optional.empty();
        assertThat(signer.sign(TENANT, "POST", PATH, BODY)).isEmpty();
    }

    @Test
    void theSchemeFollowsTheConfigurationRatherThanAFlag() {
        assertThat(signer.canSignV2()).as("nothing configured").isFalse();
        configure();
        assertThat(signer.canSignV2()).isTrue();

        // Credentials without somewhere to fetch from is not a usable configuration.
        props.setPlatformUrl("");
        assertThat(signer.canSignV2()).isFalse();
    }

    @Test
    void anUnavailableSecretPropagatesRatherThanSigningWithNothing() {
        configure();
        store.boom = new PluginSecretUnavailableException("platform away");
        assertThatThrownBy(() -> signer.sign(TENANT, "POST", PATH, BODY))
                .isInstanceOf(PluginSecretUnavailableException.class);
    }
}

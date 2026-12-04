package com.officekind.quotes.plugin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.officekind.quotes.config.PluginRegistryProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Fetching, caching and forgetting this plugin's per-tenant secret (add-plugin-registry 4.4). */
class PluginSecretStoreTest {

    private static final String TENANT = "11111111-1111-1111-1111-111111111111";
    private static final String URL =
            "http://platform:8090/api/v1/internal/plugins/ok-quotes/tenants/" + TENANT + "/secret";

    private PluginRegistryProperties props;
    private RestTemplate http;
    private MockRestServiceServer server;
    private PluginSecretStore store;
    private StubToken token;

    /** Counts fetches, so a test can tell a cached token from a re-fetched one. */
    private static final class StubToken extends PluginServiceToken {
        int invalidations;

        StubToken(PluginRegistryProperties props) {
            super(props, new RestTemplate(), java.time.Clock.systemUTC());
        }

        @Override
        public synchronized String token() {
            return "stub-token";
        }

        @Override
        public synchronized void invalidate() {
            invalidations++;
        }
    }

    @BeforeEach
    void setUp() {
        props = new PluginRegistryProperties();
        props.setPlatformUrl("http://platform:8090");
        props.setTokenUri("http://keycloak/token");
        props.setClientSecret("s3cret");
        http = new RestTemplate();
        server = MockRestServiceServer.bindTo(http).build();
        token = new StubToken(props);
        store = new PluginSecretStore(props, token, http, new ObjectMapper());
    }

    private static String body(String... entries) {
        return "{\"data\":[" + String.join(",", entries) + "]}";
    }

    private static String entry(String keyId, String secret, String status) {
        return "{\"keyId\":\"" + keyId + "\",\"secret\":\"" + secret + "\",\"status\":\"" + status + "\"}";
    }

    @Test
    void takesTheActiveSecretAndIgnoresThePreviousOne() {
        // During a rotation overlap Platform returns both. The previous one exists so a plugin
        // still holding it is not cut off; signing with it here would be choosing the older key.
        server.expect(requestTo(URL))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer stub-token"))
                .andRespond(withSuccess(body(entry("k_old", "old-secret", "PREVIOUS"),
                        entry("k_new", "new-secret", "ACTIVE")), MediaType.APPLICATION_JSON));

        assertThat(store.activeSecret(TENANT))
                .contains(new PluginSecretStore.Secret("k_new", "new-secret"));
        server.verify();
    }

    @Test
    void theSecretIsFetchedOnceAndThenRemembered() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_1", "s1", "ACTIVE")), MediaType.APPLICATION_JSON));

        assertThat(store.activeSecret(TENANT)).isPresent();
        assertThat(store.activeSecret(TENANT)).isPresent();   // no second request expected
        server.verify();
    }

    @Test
    void forgettingMakesTheNextCallFetchAgain() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_1", "s1", "ACTIVE")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_2", "s2", "ACTIVE")), MediaType.APPLICATION_JSON));

        assertThat(store.activeSecret(TENANT).orElseThrow().keyId()).isEqualTo("k_1");
        store.forget(TENANT);
        assertThat(store.activeSecret(TENANT).orElseThrow().keyId()).isEqualTo("k_2");
        server.verify();
    }

    @Test
    void aTenantWithNoEnabledInstallIsEmptyRatherThanAnError() {
        // Platform answers 404 for "never installed" and "disabled" alike, on purpose: a plugin
        // asking has no business learning which. Empty means stop, not retry.
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(store.activeSecret(TENANT)).isEmpty();
    }

    @Test
    void refusedCredentialsAreRetriableAndDropTheToken() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> store.activeSecret(TENANT))
                .isInstanceOf(PluginSecretUnavailableException.class)
                .hasMessageContaining("plugin.client-id");
        assertThat(token.invalidations).as("a stale token is worth dropping").isEqualTo(1);
    }

    @Test
    void aReplyWithNoActiveSecretIsUnavailableNotUninstalled() {
        // Should not happen — an install always has an active key. Guessing it meant "uninstalled"
        // would strand the tenant; guessing "retry" at least recovers when Platform is fixed.
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_old", "old", "PREVIOUS")), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> store.activeSecret(TENANT))
                .isInstanceOf(PluginSecretUnavailableException.class);
    }

    @Test
    void anUnreadableReplyIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> store.activeSecret(TENANT))
                .isInstanceOf(PluginSecretUnavailableException.class);
    }

    @Test
    void nothingIsCachedForATenantThatHasNoInstall() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_1", "s1", "ACTIVE")), MediaType.APPLICATION_JSON));

        assertThat(store.activeSecret(TENANT)).isEmpty();
        // Installing the plugin must take effect without restarting this service.
        assertThat(store.activeSecret(TENANT)).isPresent();
        server.verify();
    }

    @Test
    void secretsAreHeldPerTenant() {
        String other = "22222222-2222-2222-2222-222222222222";
        server.expect(requestTo(URL))
                .andRespond(withSuccess(body(entry("k_a", "sa", "ACTIVE")), MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://platform:8090/api/v1/internal/plugins/ok-quotes/tenants/"
                        + other + "/secret"))
                .andRespond(withSuccess(body(entry("k_b", "sb", "ACTIVE")), MediaType.APPLICATION_JSON));

        assertThat(store.activeSecret(TENANT).orElseThrow().value()).isEqualTo("sa");
        assertThat(store.activeSecret(other).orElseThrow().value()).isEqualTo("sb");

        store.forget(TENANT);
        assertThat(Optional.ofNullable(store.activeSecret(other).orElse(null)))
                .as("forgetting one tenant leaves the other alone")
                .contains(new PluginSecretStore.Secret("k_b", "sb"));
        server.verify();
    }
}

package com.officekind.quotes.books;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.officekind.quotes.config.BooksProperties;
import com.officekind.quotes.config.PluginRegistryProperties;
import com.officekind.quotes.plugin.PluginCallSigner;
import com.officekind.quotes.plugin.PluginSecretStore;
import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Which credentials the hand-off carries, and the one refusal worth retrying
 * (openspec: add-plugin-registry, task 4.4).
 */
class BooksClientSigningTest {

    private static final String TENANT = "11111111-1111-1111-1111-111111111111";
    private static final String URL = "http://books:8100/api/v1/books/sales-orders/from-quote";
    private static final UUID ORDER_ID = UUID.randomUUID();

    /** A secret store that records what it was told to forget, and hands out a new key after. */
    private static final class StubStore extends PluginSecretStore {
        final List<String> forgotten = new ArrayList<>();
        String keyId = "k_first";

        StubStore(PluginRegistryProperties props) {
            super(props, null, null, null);
        }

        @Override
        public Optional<Secret> activeSecret(String tenantId) {
            return Optional.of(new Secret(keyId, "secret-" + keyId));
        }

        @Override
        public void forget(String tenantId) {
            forgotten.add(tenantId);
            keyId = "k_second";
        }
    }

    private PluginRegistryProperties pluginProps;
    private StubStore store;
    private MockRestServiceServer server;
    private BooksClient client;

    @BeforeEach
    void setUp() {
        BooksProperties booksProps = new BooksProperties();
        booksProps.getService().setUrl("http://books:8100");
        booksProps.setQuoteWebhookSecret("master");

        pluginProps = new PluginRegistryProperties();
        store = new StubStore(pluginProps);
        RestTemplate http = new RestTemplate();
        server = MockRestServiceServer.bindTo(http).build();

        client = new BooksClient(http, new ObjectMapper(), new QuoteWebhookSigner(), booksProps,
                new PluginCallSigner(pluginProps, store), store);
    }

    private void configurePlugin() {
        pluginProps.setPlatformUrl("http://platform:8090");
        pluginProps.setTokenUri("http://keycloak/token");
        pluginProps.setClientSecret("s3cret");
    }

    private static BooksOrderRequest request() {
        QuoteHeader quote = new QuoteHeader();
        quote.setQuoteId(UUID.randomUUID());
        quote.setQuoteRef("Q-1");
        quote.setTenantId(TENANT);
        quote.setCustomerPartyId(UUID.randomUUID());
        quote.setCurrency("INR");

        QuoteDetail line = new QuoteDetail();
        line.setSlNo(UUID.randomUUID());
        line.setItemDesc("Rods");
        line.setItemQuantity(2);
        line.setItemUnitRate(new BigDecimal("500"));
        line.setItemDiscount(BigDecimal.ZERO);
        line.setCreatedDatetime(LocalDateTime.of(2026, 12, 4, 9, 0));
        quote.setQuoteDetails(new ArrayList<>(List.of(line)));

        return BooksOrderRequest.from(quote);
    }

    private static String created() {
        return "{\"data\":{\"order\":{\"id\":\"" + ORDER_ID + "\",\"orderNumber\":null},"
                + "\"incompleteLines\":[]}}";
    }

    private static String error(String code) {
        return "{\"error\":{\"code\":\"" + code + "\",\"message\":\"nope\"}}";
    }

    @Test
    void signsWithTheSharedSecretWhenThePluginIsNotConfigured() {
        server.expect(requestTo(URL))
                .andExpect(header("X-Webhook-Timestamp", org.hamcrest.Matchers.notNullValue(String.class)))
                .andExpect(headerDoesNotExist(PluginCallSigner.SIGNATURE))
                .andRespond(withSuccess(created(), MediaType.APPLICATION_JSON));

        assertThat(client.createSalesOrder(request()).orderId()).isEqualTo(ORDER_ID);
        server.verify();
    }

    @Test
    void signsAsARegistryPluginWhenItIsConfigured() {
        configurePlugin();
        server.expect(requestTo(URL))
                .andExpect(header(PluginCallSigner.PLUGIN_ID, "ok-quotes"))
                .andExpect(header(PluginCallSigner.KEY_ID, "k_first"))
                .andExpect(headerDoesNotExist("X-Webhook-Signature"))
                .andRespond(withSuccess(created(), MediaType.APPLICATION_JSON));

        assertThat(client.createSalesOrder(request()).orderId()).isEqualTo(ORDER_ID);
        server.verify();
    }

    /**
     * A rotation is not announced to the plugin, so a held key going stale shows up as this and
     * nothing else. One re-fetch, one retry.
     */
    @Test
    void aRotatedKeyIsFetchedAgainAndTheCallRetriedOnce() {
        configurePlugin();
        server.expect(once(), requestTo(URL))
                .andExpect(header(PluginCallSigner.KEY_ID, "k_first"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .body(error("UNKNOWN_KEY")).contentType(MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(URL))
                .andExpect(header(PluginCallSigner.KEY_ID, "k_second"))
                .andRespond(withSuccess(created(), MediaType.APPLICATION_JSON));

        assertThat(client.createSalesOrder(request()).orderId()).isEqualTo(ORDER_ID);
        assertThat(store.forgotten).containsExactly(TENANT);
        server.verify();
    }

    @Test
    void aSecondRotatedKeyIsNotRetriedAgain() {
        // Otherwise a genuinely wrong secret would loop against Platform and Books.
        configurePlugin();
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .body(error("UNKNOWN_KEY")).contentType(MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .body(error("UNKNOWN_KEY")).contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.createSalesOrder(request()))
                .isInstanceOf(BooksHandoffException.class);
        assertThat(store.forgotten).hasSize(1);
        server.verify();
    }

    @Test
    void anyOther401IsNotRetried() {
        configurePlugin();
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .body(error("BAD_SIGNATURE")).contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.createSalesOrder(request()))
                .isInstanceOf(BooksHandoffException.class);
        assertThat(store.forgotten).isEmpty();
        server.verify();
    }

    /** Books has moved to registry-only while this service is still on the shared secret. */
    @Test
    void signatureRequiredSaysWhatToConfigure() {
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .body(error("PLUGIN_SIGNATURE_REQUIRED")).contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.createSalesOrder(request()))
                .isInstanceOf(BooksHandoffException.class)
                .hasMessageContaining("finish setting up the quotes plugin");
    }

    @Test
    void aQuoteWithNoLinesNeverLeavesThisService() {
        QuoteHeader empty = new QuoteHeader();
        empty.setQuoteId(UUID.randomUUID());
        empty.setQuoteRef("Q-2");
        empty.setTenantId(TENANT);
        empty.setCustomerPartyId(UUID.randomUUID());
        empty.setQuoteDetails(new ArrayList<>());

        assertThatThrownBy(() -> client.createSalesOrder(BooksOrderRequest.from(empty)))
                .isInstanceOf(BooksHandoffException.class)
                .hasMessageContaining("nothing to order");
        server.verify();
    }
}

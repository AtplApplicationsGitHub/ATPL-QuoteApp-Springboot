package com.officekind.quotes.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class RestClientConfig {

    /**
     * Timeouts are short on purpose: a quote screen waiting on platform-service should fail
     * quickly and say so, not hang while a salesperson wonders whether the save worked.
     */
    @Bean
    public RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return new RestTemplate(factory);
    }

    /**
     * A Jackson 2 mapper for reading platform-service's replies, declared because nothing else
     * provides one. Boot 4 auto-configures Jackson 3 ({@code tools.jackson.databind.ObjectMapper}),
     * so a {@code com.fasterxml.jackson} mapper has to be asked for by name — without this bean
     * the context fails to start on PlatformClient's constructor.
     *
     * <p>Same settings as crm-api's: unknown properties are ignored so a new field on a platform
     * response is not a reason for a quote to stop working, and dates read as ISO strings rather
     * than epoch numbers.
     *
     * <p>Deliberately not {@code @ConditionalOnMissingBean}. That annotation is only dependable
     * inside an auto-configuration, where it runs after user beans are known; on a plain
     * {@code @Configuration} it is evaluated in whatever order the configurations happen to be
     * processed. With it, one restart here failed with "required a bean of type ObjectMapper that
     * could not be found" and the next succeeded. Nothing else defines one, so the condition
     * bought nothing and risked that.
     */
    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }
}

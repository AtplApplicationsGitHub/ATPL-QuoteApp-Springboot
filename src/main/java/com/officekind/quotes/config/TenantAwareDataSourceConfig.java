package com.officekind.quotes.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Wraps the auto-configured DataSource in {@link TenantAwareDataSource}.
 *
 * <p>A post-processor rather than a replacement bean, so Boot keeps owning the pool: Hikari sizing,
 * metrics and health checks are configured as usual and this only interposes on connection
 * hand-out. Flyway shares the same DataSource and so is stamped too — with no tenant in context,
 * which is what migrations need.
 */
@Configuration
public class TenantAwareDataSourceConfig {

    // static: a BeanPostProcessor has to exist before the beans it processes.
    @Bean
    public static BeanPostProcessor tenantAwareDataSourcePostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource && !(bean instanceof TenantAwareDataSource)) {
                    return new TenantAwareDataSource(dataSource);
                }
                return bean;
            }
        };
    }
}

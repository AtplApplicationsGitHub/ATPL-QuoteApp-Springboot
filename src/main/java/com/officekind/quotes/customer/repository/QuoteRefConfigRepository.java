package com.officekind.quotes.customer.repository;

import com.officekind.quotes.customer.entity.QuoteRefConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface QuoteRefConfigRepository extends JpaRepository<QuoteRefConfig, UUID> {
    Optional<QuoteRefConfig> findByTenantId(String tenantId);
}
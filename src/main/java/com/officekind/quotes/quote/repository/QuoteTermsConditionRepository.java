package com.officekind.quotes.quote.repository;

import com.officekind.quotes.quote.entity.QuoteTermsCondition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuoteTermsConditionRepository extends JpaRepository<QuoteTermsCondition, UUID> {

    // Find by ID with tenant_id filtering
    Optional<QuoteTermsCondition> findByIdAndTenantId(UUID id, String tenantId);

    // Find by quote
    List<QuoteTermsCondition> findByQuoteHeader_QuoteIdAndTenantId(UUID quoteId, String tenantId);
    List<QuoteTermsCondition> findByQuoteRefAndTenantId(String quoteRef, String tenantId);

    // Find by quote and ordered
    List<QuoteTermsCondition> findByQuoteRefAndTenantIdOrderByGroupOrderAscTermOrderAsc(
            String quoteRef, String tenantId
    );

    // Find by group
    List<QuoteTermsCondition> findByQuoteRefAndGroupNameAndTenantId(
            String quoteRef, String groupName, String tenantId
    );

    // Find all for organization
    List<QuoteTermsCondition> findByTenantId(String tenantId);

    // Delete by quote
    void deleteByQuoteHeader_QuoteIdAndTenantId(UUID quoteId, String tenantId);
    void deleteByQuoteRefAndTenantId(String quoteRef, String tenantId);

    // Count terms
    long countByQuoteRefAndTenantId(String quoteRef, String tenantId);
    long countByTenantId(String tenantId);
}
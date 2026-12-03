package com.officekind.quotes.quote.repository;

import com.officekind.quotes.quote.entity.QuoteDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuoteDetailRepository extends JpaRepository<QuoteDetail, UUID> {

    // Find by ID with tenant_id filtering
    Optional<QuoteDetail> findBySlNoAndTenantId(UUID slNo, String tenantId);

    // Find by quote
    List<QuoteDetail> findByQuoteHeader_QuoteIdAndTenantId(UUID quoteId, String tenantId);
    List<QuoteDetail> findByQuoteRefAndTenantId(String quoteRef, String tenantId);

    // Find all for organization
    List<QuoteDetail> findByTenantId(String tenantId);

    // Find by item description
    List<QuoteDetail> findByItemDescContainingIgnoreCaseAndTenantId(String itemDesc, String tenantId);

    // Delete by quote
    void deleteByQuoteHeader_QuoteIdAndTenantId(UUID quoteId, String tenantId);
    void deleteByQuoteRefAndTenantId(String quoteRef, String tenantId);

    // Count items
    long countByQuoteRefAndTenantId(String quoteRef, String tenantId);
    long countByTenantId(String tenantId);

    // Custom queries
    @Query("SELECT SUM(qd.itemValue) FROM QuoteDetail qd " +
            "WHERE qd.quoteRef = :quoteRef AND qd.tenantId = :tenantId")
    BigDecimal calculateTotalValueByQuoteRef(
            @Param("quoteRef") String quoteRef,
            @Param("tenantId") String tenantId
    );

    @Query("SELECT SUM(qd.itemQuantity) FROM QuoteDetail qd " +
            "WHERE qd.quoteRef = :quoteRef AND qd.tenantId = :tenantId")
    Integer calculateTotalQuantityByQuoteRef(
            @Param("quoteRef") String quoteRef,
            @Param("tenantId") String tenantId
    );

    @Query("SELECT qd.quoteHeader.quoteId FROM QuoteDetail qd WHERE qd.slNo = :slNo")
    UUID findQuoteIdBySlNo(@Param("slNo") UUID slNo);
}
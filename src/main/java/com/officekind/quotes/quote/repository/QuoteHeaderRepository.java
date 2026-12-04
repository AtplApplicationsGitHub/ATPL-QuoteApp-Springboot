package com.officekind.quotes.quote.repository;

import com.officekind.quotes.quote.entity.QuoteHeader;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuoteHeaderRepository extends JpaRepository<QuoteHeader, UUID> {

    // ✅ Simple lookup — no fetch, just finds the quote
    Optional<QuoteHeader> findByQuoteIdAndTenantId(UUID quoteId, String tenantId);

    // ✅ Fetch with details only (use when you need line items)
    @Query("SELECT q FROM QuoteHeader q " +
            "LEFT JOIN FETCH q.quoteDetails " +
            "WHERE q.quoteId = :quoteId AND q.tenantId = :tenantId")
    Optional<QuoteHeader> findByIdWithDetails(
            @Param("quoteId") UUID quoteId,
            @Param("tenantId") String tenantId
    );

    // ✅ Fetch with terms only — separate query avoids MultipleBagFetchException
    @Query("SELECT q FROM QuoteHeader q " +
            "LEFT JOIN FETCH q.quoteTermsConditions " +
            "WHERE q.quoteId = :quoteId AND q.tenantId = :tenantId")
    Optional<QuoteHeader> findByIdWithTerms(
            @Param("quoteId") UUID quoteId,
            @Param("tenantId") String tenantId
    );

    // ✅ List queries — no fetch needed, LAZY is fine for lists
    Optional<QuoteHeader> findByQuoteRefAndTenantId(String quoteRef, String tenantId);
    List<QuoteHeader> findByTenantId(String tenantId);
    List<QuoteHeader> findByCustomerPartyIdAndTenantId(UUID customerPartyId, String tenantId);
    List<QuoteHeader> findByQuoteDateAndTenantId(LocalDate quoteDate, String tenantId);
    List<QuoteHeader> findByQuoteDateBetweenAndTenantId(LocalDate startDate, LocalDate endDate, String tenantId);
    List<QuoteHeader> findByApprovalStatusAndTenantId(String approvalStatus, String tenantId);
    List<QuoteHeader> findByTenantIdAndApprovalStatusIn(String tenantId, List<String> statuses);
    List<QuoteHeader> findBySubmittedByAndTenantId(String submittedBy, String tenantId);

    long countByQuoteDateAndTenantId(LocalDate quoteDate, String tenantId);
    long countByTenantId(String tenantId);
    long countByApprovalStatusAndTenantId(String approvalStatus, String tenantId);
    boolean existsByQuoteRefAndTenantId(String quoteRef, String tenantId);

    @Query("SELECT qh FROM QuoteHeader qh WHERE qh.tenantId = :tenantId " +
            "AND qh.quoteDate BETWEEN :startDate AND :endDate " +
            "AND qh.approvalStatus = :status")
    List<QuoteHeader> findQuotesByDateRangeAndStatus(
            @Param("tenantId") String tenantId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("status") String status);

    @Query("SELECT qh FROM QuoteHeader qh WHERE qh.tenantId = :tenantId " +
            "AND qh.totalValue > :minValue ORDER BY qh.totalValue DESC")
    List<QuoteHeader> findHighValueQuotes(
            @Param("tenantId") String tenantId,
            @Param("minValue") BigDecimal minValue);

    @Query("SELECT q FROM QuoteHeader q WHERE q.tenantId = :tenantId")
    List<QuoteHeader> findByTenantIdWithCustomer(@Param("tenantId") String tenantId);

    @Query("SELECT q FROM QuoteHeader q LEFT JOIN FETCH q.quoteDetails WHERE q.tenantId = :tenantId")
    List<QuoteHeader> findByTenantIdWithDetails(@Param("tenantId") String tenantId);

    @Query("SELECT q FROM QuoteHeader q LEFT JOIN FETCH q.quoteTermsConditions WHERE q.tenantId = :tenantId")
    List<QuoteHeader> findByTenantIdWithTerms(@Param("tenantId") String tenantId);

    @Query("SELECT q FROM QuoteHeader q WHERE q.quoteId = :quoteId AND q.tenantId = :tenantId")
    Optional<QuoteHeader> findByIdWithCustomer(@Param("quoteId") UUID quoteId, @Param("tenantId") String tenantId);

    @Query("SELECT q FROM QuoteHeader q WHERE q.quoteRef = :quoteRef AND q.tenantId = :tenantId")
    Optional<QuoteHeader> findByQuoteRefAndTenantIdWithCustomer(@Param("quoteRef") String quoteRef, @Param("tenantId") String tenantId);

    @Query("SELECT q FROM QuoteHeader q WHERE q.customerPartyId = :customerId AND q.tenantId = :tenantId")
    List<QuoteHeader> findByCustomerIdAndTenantIdWithCustomer(@Param("customerId") UUID customerId, @Param("tenantId") String tenantId);

    @Query("SELECT qh FROM QuoteHeader qh WHERE qh.tenantId = :tenantId " +
            "AND qh.quoteDate >= :sinceDate ORDER BY qh.quoteDate DESC")
    List<QuoteHeader> findRecentQuotes(
            @Param("tenantId") String tenantId,
            @Param("sinceDate") LocalDate sinceDate);

    /**
     * Report rows for a date window, optionally narrowed by customer name.
     *
     * <p>{@code customerName} must not be null — pass an empty string for "any customer", which
     * {@code LIKE '%%'} answers. The obvious form, {@code :customerName IS NULL OR LOWER(...)},
     * looks right and fails: with a null bound into a string function PostgreSQL cannot infer the
     * parameter's type, sends it as {@code bytea}, and the whole statement dies on
     * {@code function lower(bytea) does not exist}. The report has never worked without a customer
     * filter because of it.
     */
    @Query("SELECT q FROM QuoteHeader q " +
            "WHERE q.tenantId = :tenantId " +
            "AND LOWER(q.customerName) LIKE LOWER(CONCAT('%', :customerName, '%')) " +
            "AND q.quoteDate BETWEEN :fromDate AND :toDate " +
            "ORDER BY q.quoteDate ASC")
    List<QuoteHeader> findForReportWithCustomer(
            @Param("tenantId") String tenantId,
            @Param("customerName") String customerName,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    // Step 2: fetch details for those same headers (avoids MultipleBagFetchException)
    @Query("SELECT q FROM QuoteHeader q " +
            "LEFT JOIN FETCH q.quoteDetails " +
            "WHERE q.quoteId IN :quoteIds")
    List<QuoteHeader> findWithDetailsByIds(@Param("quoteIds") List<UUID> quoteIds);
}
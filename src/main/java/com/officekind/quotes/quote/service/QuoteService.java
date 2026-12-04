package com.officekind.quotes.quote.service;

import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.entity.QuoteTermsCondition;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuoteService {

    List<QuoteHeader> getAllQuotes(String tenantId);
    Optional<QuoteHeader> getQuoteById(UUID quoteId, String tenantId);
    Optional<QuoteHeader> getQuoteByRef(String quoteRef, String tenantId);
    void updateQuoteTerms(UUID quoteId, List<QuoteTermsCondition> terms, String tenantId, UUID userId);
    List<QuoteHeader> getQuotesByCustomerId(UUID customerId, String tenantId);
    QuoteHeader createQuote(QuoteHeader quoteHeader, String tenantId, UUID userId);
    QuoteHeader updateQuote(UUID quoteId, QuoteHeader quoteHeader, String tenantId, UUID userId);
    void deleteQuote(UUID quoteId, String tenantId);
    QuoteDetail addQuoteDetail(QuoteDetail quoteDetail, String tenantId, UUID userId);
    QuoteDetail updateQuoteDetail(UUID slNo, QuoteDetail quoteDetail, String tenantId, UUID userId);
    void deleteQuoteDetail(UUID slNo, String tenantId);

    // Increments serial and saves — called only on actual quote creation
    String generateNextQuoteRef(String tenantId);

    // Read-only preview — does NOT increment serial
    String peekNextQuoteRef(String tenantId);
}
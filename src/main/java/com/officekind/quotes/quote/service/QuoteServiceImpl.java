package com.officekind.quotes.quote.service;

import com.officekind.quotes.customer.entity.QuoteRefConfig;
import com.officekind.quotes.platform.PlatformClient;
import com.officekind.quotes.platform.PlatformParty;
import com.officekind.quotes.customer.repository.QuoteRefConfigRepository;
import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.entity.QuoteTermsCondition;
import com.officekind.quotes.quote.repository.QuoteDetailRepository;
import com.officekind.quotes.quote.repository.QuoteHeaderRepository;
import com.officekind.quotes.quote.repository.QuoteTermsConditionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class QuoteServiceImpl implements QuoteService {

    // REMOVE all 5 @Autowired fields, REPLACE with:
    private final QuoteHeaderRepository quoteHeaderRepository;
    private final QuoteDetailRepository quoteDetailRepository;
    private final QuoteTermsConditionRepository quoteTermsConditionRepository;
    private final PlatformClient platformClient;
    private final QuoteRefConfigRepository quoteRefConfigRepository;

    public QuoteServiceImpl(QuoteHeaderRepository quoteHeaderRepository,
                            QuoteDetailRepository quoteDetailRepository,
                            QuoteTermsConditionRepository quoteTermsConditionRepository,
                            PlatformClient platformClient,
                            QuoteRefConfigRepository quoteRefConfigRepository) {
        this.quoteHeaderRepository = quoteHeaderRepository;
        this.quoteDetailRepository = quoteDetailRepository;
        this.quoteTermsConditionRepository = quoteTermsConditionRepository;
        this.platformClient = platformClient;
        this.quoteRefConfigRepository = quoteRefConfigRepository;
    }

    // ── Queries ───────────────────────────────────────────────────────

    @Override
    public List<QuoteHeader> getAllQuotes(String tenantId) {
        List<QuoteHeader> quotes = quoteHeaderRepository.findByTenantIdWithCustomer(tenantId);

        List<QuoteHeader> quotesWithDetails = quoteHeaderRepository.findByTenantIdWithDetails(tenantId);
        List<QuoteHeader> quotesWithTerms = quoteHeaderRepository.findByTenantIdWithTerms(tenantId);

        Map<UUID, QuoteHeader> detailsMap = quotesWithDetails.stream()
                .collect(java.util.stream.Collectors.toMap(QuoteHeader::getQuoteId, q -> q));

        Map<UUID, QuoteHeader> termsMap = quotesWithTerms.stream()
                .collect(java.util.stream.Collectors.toMap(QuoteHeader::getQuoteId, q -> q));

        quotes.forEach(q -> {
            QuoteHeader withDetails = detailsMap.get(q.getQuoteId());
            if (withDetails != null) q.setQuoteDetails(withDetails.getQuoteDetails());

            QuoteHeader withTerms = termsMap.get(q.getQuoteId());
            if (withTerms != null) q.setQuoteTermsConditions(withTerms.getQuoteTermsConditions());
        });

        return quotes;
    }

    @Override
    public Optional<QuoteHeader> getQuoteById(UUID quoteId, String tenantId) {
        Optional<QuoteHeader> quote = quoteHeaderRepository.findByIdWithCustomer(quoteId, tenantId);

        quote.ifPresent(q -> {
            quoteHeaderRepository.findByIdWithDetails(quoteId, tenantId)
                    .ifPresent(qWithDetails ->
                            q.setQuoteDetails(qWithDetails.getQuoteDetails()));

            quoteHeaderRepository.findByIdWithTerms(quoteId, tenantId)
                    .ifPresent(qWithTerms ->
                            q.setQuoteTermsConditions(qWithTerms.getQuoteTermsConditions()));
        });

        return quote;
    }

    @Override
    public Optional<QuoteHeader> getQuoteByRef(String quoteRef, String tenantId) {
        Optional<QuoteHeader> quote = quoteHeaderRepository.findByQuoteRefAndTenantIdWithCustomer(quoteRef, tenantId);

        quote.ifPresent(q -> {
            quoteHeaderRepository.findByIdWithDetails(q.getQuoteId(), tenantId)
                    .ifPresent(qWithDetails ->
                            q.setQuoteDetails(qWithDetails.getQuoteDetails()));

            quoteHeaderRepository.findByIdWithTerms(q.getQuoteId(), tenantId)
                    .ifPresent(qWithTerms ->
                            q.setQuoteTermsConditions(qWithTerms.getQuoteTermsConditions()));
        });

        return quote;
    }

    @Override
    public List<QuoteHeader> getQuotesByCustomerId(UUID customerId, String tenantId) {
        List<QuoteHeader> quotes = quoteHeaderRepository.findByCustomerIdAndTenantIdWithCustomer(customerId, tenantId);

        List<QuoteHeader> quotesWithDetails = quoteHeaderRepository.findByTenantIdWithDetails(tenantId);
        List<QuoteHeader> quotesWithTerms = quoteHeaderRepository.findByTenantIdWithTerms(tenantId);

        Map<UUID, QuoteHeader> detailsMap = quotesWithDetails.stream()
                .collect(java.util.stream.Collectors.toMap(QuoteHeader::getQuoteId, q -> q));

        Map<UUID, QuoteHeader> termsMap = quotesWithTerms.stream()
                .collect(java.util.stream.Collectors.toMap(QuoteHeader::getQuoteId, q -> q));

        quotes.forEach(q -> {
            QuoteHeader withDetails = detailsMap.get(q.getQuoteId());
            if (withDetails != null) q.setQuoteDetails(withDetails.getQuoteDetails());

            QuoteHeader withTerms = termsMap.get(q.getQuoteId());
            if (withTerms != null) q.setQuoteTermsConditions(withTerms.getQuoteTermsConditions());
        });

        return quotes;
    }

    // ── Create ────────────────────────────────────────────────────────

    @Override
    public QuoteHeader createQuote(QuoteHeader quoteHeader, String tenantId, UUID userId) {

        quoteHeader.setTenantId(tenantId);
        quoteHeader.setCreatedBy(userId);
        quoteHeader.setUpdatedBy(userId);
        quoteHeader.setQuoteDate(LocalDate.now());
        quoteHeader.setQuoteRef(generateNextQuoteRef(tenantId));

        // The customer is a platform party. Read it through the caller's own token, then write
        // what the quotation says about it onto the quote itself: a sent document must keep
        // reading the way it was sent, whatever the party master does later.
        if (quoteHeader.getCustomerPartyId() != null) {
            PlatformParty party = platformClient.getParty(quoteHeader.getCustomerPartyId());
            quoteHeader.setCustomerPartyId(party.getId());
            quoteHeader.setCustomerName(party.documentName());
            quoteHeader.setCustomerCountryCode(party.getCountryCode());
        }

        // ✅ Use shared helper for totals
        recalculateTotals(quoteHeader);

        QuoteHeader savedQuote = quoteHeaderRepository.save(quoteHeader);

        // ✅ Save incoming terms
        if (quoteHeader.getIncomingTerms() != null) {
            for (QuoteTermsCondition term : quoteHeader.getIncomingTerms()) {
                term.setTenantId(tenantId);
                term.setQuoteHeader(savedQuote);
                term.setQuoteRef(savedQuote.getQuoteRef());
                term.setCreatedBy(userId);
                term.setUpdatedBy(userId);
            }
            quoteTermsConditionRepository.saveAll(quoteHeader.getIncomingTerms());
        }

        return savedQuote;
    }

    // ── Update ────────────────────────────────────────────────────────

    @Override
    public QuoteHeader updateQuote(UUID quoteId, QuoteHeader quoteHeader,
                                   String tenantId, UUID userId) {
        QuoteHeader existing = quoteHeaderRepository.findByQuoteIdAndTenantId(quoteId, tenantId)
                .orElseThrow(() -> new RuntimeException(
                        "Quote not found with id: " + quoteId));

        // Same snapshot rule on update: re-read the party and restate it on the quote, so an
        // edit picks up a corrected name while a quote nobody edits keeps the one it was sent with.
        if (quoteHeader.getCustomerPartyId() != null) {
            PlatformParty party = platformClient.getParty(quoteHeader.getCustomerPartyId());
            existing.setCustomerPartyId(party.getId());
            existing.setCustomerName(party.documentName());
            existing.setCustomerCountryCode(party.getCountryCode());
            existing.setCustomerAddress1(quoteHeader.getCustomerAddress1());
            existing.setCustomerAddress2(quoteHeader.getCustomerAddress2());
            existing.setCustomerCity(quoteHeader.getCustomerCity());
            existing.setCustomerStateProvince(quoteHeader.getCustomerStateProvince());
            existing.setCustomerEmail(quoteHeader.getCustomerEmail());
        }

        existing.setQuoteDate(quoteHeader.getQuoteDate());
        existing.setCurrency(quoteHeader.getCurrency());
        existing.setUpdatedBy(userId);

        // ✅ Reset approval status if previously approved/rejected
        String currentStatus = existing.getApprovalStatus();
        if ("APPROVED".equals(currentStatus) || "REJECTED".equals(currentStatus)) {
            existing.setApprovalStatus("DRAFT");
            existing.setApprovedBy(null);
            existing.setRejectionReason(null);
        }

        // ✅ Recalculate totals from DB — not from LAZY collection
        List<QuoteDetail> allDetails = quoteDetailRepository
                .findByQuoteHeader_QuoteIdAndTenantId(quoteId, tenantId);

        int totalQty = allDetails.stream()
                .mapToInt(d -> d.getItemQuantity() != null ? d.getItemQuantity() : 0)
                .sum();

        BigDecimal totalValue = allDetails.stream()
                .map(d -> d.getItemValue() != null ? d.getItemValue() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        existing.setTotalQuantity(totalQty);
        existing.setTotalValue(totalValue);

        return quoteHeaderRepository.save(existing);
    }

    @Override
    public void updateQuoteTerms(UUID quoteId, List<QuoteTermsCondition> terms,
                                 String tenantId, UUID userId) {
        QuoteHeader header = quoteHeaderRepository.findByIdWithTerms(quoteId, tenantId)
                .orElseThrow(() -> new RuntimeException(
                        "Quote not found with id: " + quoteId));

        // ✅ Delete existing then flush before re-inserting
        List<QuoteTermsCondition> existingTerms = quoteTermsConditionRepository
                .findByQuoteHeader_QuoteIdAndTenantId(quoteId, tenantId);
        quoteTermsConditionRepository.deleteAll(existingTerms);
        quoteTermsConditionRepository.flush(); // ✅ prevents constraint violation on re-insert

        for (QuoteTermsCondition term : terms) {
            term.setTenantId(tenantId);
            term.setQuoteHeader(header);
            term.setQuoteRef(header.getQuoteRef());
            term.setCreatedBy(userId);
            term.setUpdatedBy(userId);
        }
        quoteTermsConditionRepository.saveAll(terms);
    }

    // ── Delete ────────────────────────────────────────────────────────

    @Override
    public void deleteQuote(UUID quoteId, String tenantId) {
        QuoteHeader quote = quoteHeaderRepository.findByQuoteIdAndTenantId(quoteId, tenantId)
                .orElseThrow(() -> new RuntimeException(
                        "Quote not found with id: " + quoteId));
        quoteHeaderRepository.delete(quote);
    }

    // ── Quote Details ─────────────────────────────────────────────────

    @Override
    public QuoteDetail addQuoteDetail(QuoteDetail quoteDetail, String tenantId, UUID userId) {
        UUID quoteId = quoteDetail.getQuoteId();
        QuoteHeader header = quoteHeaderRepository.findByQuoteIdAndTenantId(quoteId, tenantId)
                .orElseThrow(() -> new RuntimeException(
                        "Quote not found with id: " + quoteId));

        quoteDetail.setTenantId(tenantId);
        quoteDetail.setQuoteHeader(header);
        quoteDetail.setQuoteRef(header.getQuoteRef());
        quoteDetail.setCreatedBy(userId);
        quoteDetail.setUpdatedBy(userId);

        // ✅ use shared helper
        quoteDetail.setItemValue(calculateItemValue(
                quoteDetail.getItemQuantity(),
                quoteDetail.getItemUnitRate(),
                quoteDetail.getItemDiscount()
        ));

        QuoteDetail savedDetail = quoteDetailRepository.save(quoteDetail);
        recalculateHeaderTotals(quoteId, tenantId, userId);
        return savedDetail;
    }

    @Override
    public QuoteDetail updateQuoteDetail(UUID slNo, QuoteDetail quoteDetail,
                                         String tenantId, UUID userId) {
        QuoteDetail existingDetail = quoteDetailRepository.findBySlNoAndTenantId(slNo, tenantId)
                .orElseThrow(() -> new RuntimeException(
                        "Quote detail not found with slNo: " + slNo));

        // ✅ get headerId before any changes — avoids LAZY access after save
        UUID headerId = quoteDetailRepository.findQuoteIdBySlNo(slNo);

        existingDetail.setItemDesc(quoteDetail.getItemDesc());
        existingDetail.setItemUnitRate(quoteDetail.getItemUnitRate());
        existingDetail.setItemQuantity(quoteDetail.getItemQuantity());
        existingDetail.setItemDiscount(quoteDetail.getItemDiscount());
        existingDetail.setUpdatedBy(userId);

        // ✅ use shared helper
        existingDetail.setItemValue(calculateItemValue(
                quoteDetail.getItemQuantity(),
                quoteDetail.getItemUnitRate(),
                quoteDetail.getItemDiscount()
        ));

        QuoteDetail updatedDetail = quoteDetailRepository.save(existingDetail);
        recalculateHeaderTotals(headerId, tenantId, userId);
        return updatedDetail;
    }

    @Override
    public void deleteQuoteDetail(UUID slNo, String tenantId) {
        QuoteDetail detail = quoteDetailRepository.findBySlNoAndTenantId(slNo, tenantId)
                .orElseThrow(() -> new RuntimeException("Quote detail not found"));

        // ✅ fetch headerId via repo query — no LAZY relationship access
        UUID headerId = quoteDetailRepository.findQuoteIdBySlNo(slNo);

        quoteDetailRepository.delete(detail);
        recalculateHeaderTotals(headerId, tenantId, null);
    }

    // ── Quote Reference Generation ────────────────────────────────────

    @Override
    public String generateNextQuoteRef(String tenantId) {
        LocalDate today = LocalDate.now();
        QuoteRefConfig config = getOrCreateConfig(tenantId, today);

        boolean shouldReset = shouldResetSerial(config, today);
        if (shouldReset) {
            config.setLastSerial(0);
            config.setLastResetDate(today);
        }

        int nextSerial = config.getLastSerial() + 1;
        config.setLastSerial(nextSerial);
        quoteRefConfigRepository.save(config);

        return buildRef(config, nextSerial, today);
    }

    @Override
    public String peekNextQuoteRef(String tenantId) {
        LocalDate today = LocalDate.now();
        QuoteRefConfig config = getOrCreateConfig(tenantId, today);

        boolean shouldReset = shouldResetSerial(config, today);
        int nextSerial = (shouldReset ? 0 : config.getLastSerial()) + 1;

        return buildRef(config, nextSerial, today);
    }

    // ── Private Helpers ───────────────────────────────────────────────

    // ✅ Extracted reset logic — shared by generate and peek
    private boolean shouldResetSerial(QuoteRefConfig config, LocalDate today) {
        LocalDate lastReset = config.getLastResetDate();
        return switch (config.getResetType()) {
            case "MONTHLY" -> lastReset == null
                    || lastReset.getMonth() != today.getMonth()
                    || lastReset.getYear() != today.getYear();
            case "YEARLY" -> lastReset == null
                    || lastReset.getYear() != today.getYear();
            case "AT_VALUE" -> config.getResetAtValue() != null
                    && config.getLastSerial() >= config.getResetAtValue();
            default -> false;
        };
    }

    private QuoteRefConfig getOrCreateConfig(String tenantId, LocalDate today) {
        return quoteRefConfigRepository.findByTenantId(tenantId)
                .orElseGet(() -> {
                    QuoteRefConfig def = new QuoteRefConfig();
                    def.setTenantId(tenantId);
                    def.setLastSerial(0);
                    def.setLastResetDate(today);
                    return quoteRefConfigRepository.save(def);
                });
    }

    private String buildRef(QuoteRefConfig config, int serial, LocalDate date) {
        String datePart = buildDatePart(config.getDateFormat(), date);
        String serialPart = String.format("%0" + config.getSerialDigits() + "d", serial);
        String sep = config.getSeparator() != null ? config.getSeparator() : "-";

        StringBuilder ref = new StringBuilder();
        ref.append(config.getPrefix() != null ? config.getPrefix() : "Q");
        if (!datePart.isEmpty()) ref.append(sep).append(datePart);
        ref.append(sep).append(serialPart);
        if (config.getSuffix() != null && !config.getSuffix().isBlank()) {
            ref.append(sep).append(config.getSuffix());
        }
        return ref.toString();
    }

    private String buildDatePart(String format, LocalDate date) {
        if (format == null || format.isBlank() || "NONE".equals(format)) return "";
        return format
                .replace("yyyy", String.valueOf(date.getYear()))
                .replace("mmm",  date.getMonth().getDisplayName(
                        java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH))
                .replace("mm",   String.format("%02d", date.getMonthValue()))
                .replace("dd",   String.format("%02d", date.getDayOfMonth()))
                .replace("yy",   String.valueOf(date.getYear()).substring(2));
    }

    // ✅ Shared item value calculator — eliminates duplication
    private BigDecimal calculateItemValue(Integer quantity, BigDecimal unitRate,
                                          BigDecimal discount) {
        if (quantity == null || unitRate == null) return BigDecimal.ZERO;
        BigDecimal qty = new BigDecimal(quantity);
        BigDecimal disc = discount != null ? discount : BigDecimal.ZERO;
        BigDecimal discMultiplier = BigDecimal.ONE.subtract(
                disc.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        return qty.multiply(unitRate).multiply(discMultiplier)
                .setScale(2, RoundingMode.HALF_UP);
    }

    // ✅ Used by recalculateTotals on new quote creation
    private void recalculateTotals(QuoteHeader quoteHeader) {
        if (quoteHeader.getQuoteDetails() == null
                || quoteHeader.getQuoteDetails().isEmpty()) {
            quoteHeader.setTotalQuantity(0);
            quoteHeader.setTotalValue(BigDecimal.ZERO);
            return;
        }

        int totalQty = 0;
        BigDecimal totalValue = BigDecimal.ZERO;

        for (QuoteDetail detail : quoteHeader.getQuoteDetails()) {
            detail.setTenantId(quoteHeader.getTenantId());
            detail.setQuoteHeader(quoteHeader);
            detail.setQuoteRef(quoteHeader.getQuoteRef());
            detail.setCreatedBy(quoteHeader.getCreatedBy());
            detail.setUpdatedBy(quoteHeader.getUpdatedBy());

            // ✅ use shared helper
            BigDecimal itemValue = calculateItemValue(
                    detail.getItemQuantity(),
                    detail.getItemUnitRate(),
                    detail.getItemDiscount()
            );
            detail.setItemValue(itemValue);

            totalQty += detail.getItemQuantity() != null ? detail.getItemQuantity() : 0;
            totalValue = totalValue.add(itemValue);
        }

        quoteHeader.setTotalQuantity(totalQty);
        quoteHeader.setTotalValue(totalValue.setScale(2, RoundingMode.HALF_UP));
    }

    // ✅ Used after add/update/delete of individual line items
    private void recalculateHeaderTotals(UUID quoteId, String tenantId, UUID userId) {
        QuoteHeader header = quoteHeaderRepository.findByQuoteIdAndTenantId(quoteId, tenantId)
                .orElseThrow(() -> new RuntimeException("Quote not found"));

        List<QuoteDetail> allDetails = quoteDetailRepository
                .findByQuoteHeader_QuoteIdAndTenantId(quoteId, tenantId);

        int totalQty = allDetails.stream()
                .mapToInt(d -> d.getItemQuantity() != null ? d.getItemQuantity() : 0)
                .sum();

        BigDecimal totalValue = allDetails.stream()
                .map(d -> d.getItemValue() != null ? d.getItemValue() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        header.setTotalQuantity(totalQty);
        header.setTotalValue(totalValue);
        if (userId != null) header.setUpdatedBy(userId);
        quoteHeaderRepository.save(header);
    }
}
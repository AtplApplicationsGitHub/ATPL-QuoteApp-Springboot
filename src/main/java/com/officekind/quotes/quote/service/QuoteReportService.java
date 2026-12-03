package com.officekind.quotes.quote.service;

import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.entity.QuoteReportRequest;
import com.officekind.quotes.quote.entity.QuoteReportRow;
import com.officekind.quotes.quote.repository.QuoteHeaderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class QuoteReportService {

    private final QuoteHeaderRepository quoteHeaderRepository;
    @Transactional(readOnly = true)
    public List<QuoteReportRow> generateReport(QuoteReportRequest request) {
        LocalDate[] range = resolveDateRange(request);
        LocalDate from = range[0];
        LocalDate to   = range[1];

        List<QuoteHeader> headers = quoteHeaderRepository.findForReportWithCustomer(
                request.getTenantId(),
                request.getCustomerName(),
                range[0], range[1]
        );

        List<QuoteReportRow> rows = new ArrayList<>();

        for (QuoteHeader h : headers) {
            String customerName = h.getCustomer() != null
                    ? h.getCustomer().getName()
                    : "";

            if (h.getQuoteDetails() == null || h.getQuoteDetails().isEmpty()) {
                // Header with no detail lines — still show one row
                rows.add(new QuoteReportRow(
                        h.getQuoteDate(),
                        h.getQuoteRef(),
                        h.getTotalValue(),
                        "",
                        customerName
                ));
            } else {
                // One row per line item
                for (var detail : h.getQuoteDetails()) {
                    rows.add(new QuoteReportRow(
                            h.getQuoteDate(),
                            h.getQuoteRef(),
                            h.getTotalValue(),
                            detail.getItemDesc(),
                            customerName
                    ));
                }
            }
        }

        return rows;
    }

    // ─── Date range resolver ───────────────────────────────────────────────

    private LocalDate[] resolveDateRange(QuoteReportRequest req) {
        LocalDate today = LocalDate.now();

        return switch (req.getDurationType()) {
            case "LAST_MONTH" -> new LocalDate[]{
                    today.minusMonths(1).withDayOfMonth(1),
                    today.minusMonths(1).withDayOfMonth(
                            today.minusMonths(1).lengthOfMonth())
            };
            case "LAST_6_MONTHS" -> new LocalDate[]{
                    today.minusMonths(6).withDayOfMonth(1),
                    today
            };
            case "FINANCIAL_YEAR" -> resolveFinancialYear(req.getFyType(), today);
            case "CUSTOM" -> new LocalDate[]{
                    req.getFromDate(),
                    req.getToDate()
            };
            default -> throw new IllegalArgumentException(
                    "Unknown durationType: " + req.getDurationType());
        };
    }

    private LocalDate[] resolveFinancialYear(String fyType, LocalDate today) {
        if ("APR_MAR".equals(fyType)) {
            // Indian FY: April 1 → March 31
            int fyStartYear = today.getMonthValue() >= 4
                    ? today.getYear()
                    : today.getYear() - 1;
            return new LocalDate[]{
                    LocalDate.of(fyStartYear, 4, 1),
                    LocalDate.of(fyStartYear + 1, 3, 31)
            };
        } else {
            // Calendar FY: Jan 1 → Dec 31
            return new LocalDate[]{
                    LocalDate.of(today.getYear(), 1, 1),
                    LocalDate.of(today.getYear(), 12, 31)
            };
        }
    }
}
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

        // Empty, never null: see findForReportWithCustomer for why a null here breaks the query.
        String customerFilter = request.getCustomerName() == null ? "" : request.getCustomerName();

        List<QuoteHeader> headers = quoteHeaderRepository.findForReportWithCustomer(
                request.getTenantId(),
                customerFilter,
                range[0], range[1]
        );

        List<QuoteReportRow> rows = new ArrayList<>();

        for (QuoteHeader h : headers) {
            String customerName = h.getCustomerName() != null
                    ? h.getCustomerName()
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

    /**
     * The window the report covers.
     *
     * <p>Every refusal here is an {@link IllegalArgumentException}, which platform-core's handler
     * answers as a 400 naming what was wrong. It used to switch straight on {@code durationType},
     * so a request body without one threw a {@code NullPointerException} and the caller was told
     * the server had failed — and a {@code CUSTOM} range with no dates passed two nulls into the
     * query rather than saying what was missing.
     */
    private LocalDate[] resolveDateRange(QuoteReportRequest req) {
        LocalDate today = LocalDate.now();

        if (req.getDurationType() == null || req.getDurationType().isBlank()) {
            throw new IllegalArgumentException(
                    "durationType is required: LAST_MONTH, LAST_6_MONTHS, FINANCIAL_YEAR or CUSTOM");
        }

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
            case "CUSTOM" -> customRange(req);
            default -> throw new IllegalArgumentException(
                    "Unknown durationType: " + req.getDurationType());
        };
    }

    private static LocalDate[] customRange(QuoteReportRequest req) {
        if (req.getFromDate() == null || req.getToDate() == null) {
            throw new IllegalArgumentException(
                    "fromDate and toDate are both required when durationType is CUSTOM");
        }
        if (req.getFromDate().isAfter(req.getToDate())) {
            throw new IllegalArgumentException("fromDate is after toDate");
        }
        return new LocalDate[]{req.getFromDate(), req.getToDate()};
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
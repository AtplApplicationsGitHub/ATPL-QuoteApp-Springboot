package com.officekind.quotes.quote.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class QuoteReportRequest {

    private String customerName;          // partial match supported

    // LAST_MONTH | LAST_6_MONTHS | FINANCIAL_YEAR | CUSTOM
    private String durationType;

    // Only used when durationType = CUSTOM
    private LocalDate fromDate;
    private LocalDate toDate;

    // Only used when durationType = FINANCIAL_YEAR
    // JAN_DEC | APR_MAR
    private String fyType;

    // org scoping (set from JWT in controller, not sent by client)
    private java.util.UUID orgId;
}


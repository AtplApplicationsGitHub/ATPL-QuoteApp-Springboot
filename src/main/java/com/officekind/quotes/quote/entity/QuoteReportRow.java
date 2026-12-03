package com.officekind.quotes.quote.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
public class QuoteReportRow {
    private LocalDate quoteDate;
    private String quoteRef;
    private BigDecimal quoteValue;       // totalValue from QuoteHeader
    private String itemDesc;             // itemDesc from QuoteDetail (one row per line item)
    private String customerName;
}
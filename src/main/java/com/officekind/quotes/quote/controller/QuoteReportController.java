package com.officekind.quotes.quote.controller;
import org.springframework.transaction.annotation.Transactional;
import com.officekind.quotes.quote.entity.QuoteReportRequest;
import com.officekind.quotes.quote.entity.QuoteReportRow;
import com.officekind.quotes.quote.service.QuoteReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/quotes/report")
@RequiredArgsConstructor
public class QuoteReportController {

    private final QuoteReportService quoteReportService;

    @PostMapping
    public ResponseEntity<List<QuoteReportRow>> generateReport(
            @RequestBody QuoteReportRequest request,
            @RequestHeader("X-Org-Id") String orgId   // or extract from JWT — adjust to your pattern
    ) {
        request.setOrgId(UUID.fromString(orgId));
        List<QuoteReportRow> rows = quoteReportService.generateReport(request);
        return ResponseEntity.ok(rows);
    }
}
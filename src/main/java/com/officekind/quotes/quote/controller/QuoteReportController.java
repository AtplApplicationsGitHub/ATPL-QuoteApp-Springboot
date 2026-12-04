package com.officekind.quotes.quote.controller;

import com.adventsys.platform.dto.ApiResponse;
import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.quote.entity.QuoteReportRequest;
import com.officekind.quotes.quote.entity.QuoteReportRow;
import com.officekind.quotes.quote.service.QuoteReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/quotes/report")
@RequiredArgsConstructor
public class QuoteReportController {

    private final QuoteReportService quoteReportService;
    private final SecurityHelper securityHelper;

    /**
     * The tenant comes from the caller's token. It used to come from an {@code X-Org-Id} request
     * header, with a comment reading "or extract from JWT — adjust to your pattern": any caller
     * could report on any organisation's quotes by changing one header value.
     */
    @PostMapping
    public ResponseEntity<ApiResponse<List<QuoteReportRow>>> generateReport(
            @RequestBody QuoteReportRequest request) {
        request.setTenantId(securityHelper.getCurrentTenantId());
        List<QuoteReportRow> rows = quoteReportService.generateReport(request);
        return ResponseEntity.ok(ApiResponse.ok(rows));
    }
}

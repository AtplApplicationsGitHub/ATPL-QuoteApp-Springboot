package com.officekind.quotes.quote.controller;

import com.adventsys.platform.dto.ApiResponse;
import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.quote.entity.QuoteRefConfig;
import com.officekind.quotes.quote.repository.QuoteRefConfigRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * How this tenant numbers its quotes: prefix, separator, date part, serial width, when it resets.
 */
@RestController
@RequestMapping("/api/quote-ref-config")
// CORS is one decision for the whole service, in SecurityConfig. The @CrossOrigin that was here
// named a Netlify deploy preview of the old standalone app.
public class QuoteRefConfigController {

    private final QuoteRefConfigRepository configRepository;
    private final SecurityHelper securityHelper;

    public QuoteRefConfigController(QuoteRefConfigRepository configRepository,
                                    SecurityHelper securityHelper) {
        this.configRepository = configRepository;
        this.securityHelper   = securityHelper;
    }

    /**
     * A tenant that has never saved one gets the defaults, unsaved. Answering 404 would make the
     * settings screen handle "no row yet" as an error, which it is not.
     */
    @GetMapping
    public ResponseEntity<ApiResponse<QuoteRefConfig>> getConfig() {
        String tenantId = securityHelper.getCurrentTenantId();
        QuoteRefConfig config = configRepository.findByTenantId(tenantId)
                .orElseGet(() -> defaultConfig(tenantId));
        return ResponseEntity.ok(ApiResponse.ok(config));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<QuoteRefConfig>> saveConfig(@RequestBody QuoteRefConfig config) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        QuoteRefConfig existing = configRepository.findByTenantId(tenantId)
                .orElseGet(() -> {
                    QuoteRefConfig c = new QuoteRefConfig();
                    c.setTenantId(tenantId);
                    c.setCreatedBy(userId);
                    c.setLastSerial(0);
                    return c;
                });

        existing.setPrefix(config.getPrefix());
        existing.setSeparator(config.getSeparator());
        existing.setDateFormat(config.getDateFormat());
        existing.setSerialDigits(config.getSerialDigits());
        existing.setResetType(config.getResetType());
        existing.setResetAtValue(config.getResetAtValue());
        existing.setSuffix(config.getSuffix());
        existing.setUpdatedBy(userId);
        existing.setLastSerial(config.getLastSerial());

        return ResponseEntity.ok(ApiResponse.ok(configRepository.save(existing)));
    }

    private QuoteRefConfig defaultConfig(String tenantId) {
        QuoteRefConfig c = new QuoteRefConfig();
        c.setTenantId(tenantId);
        return c;
    }
}

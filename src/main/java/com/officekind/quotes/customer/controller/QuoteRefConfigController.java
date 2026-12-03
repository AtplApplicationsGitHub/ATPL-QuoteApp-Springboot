package com.officekind.quotes.customer.controller;

import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.customer.entity.QuoteRefConfig;
import com.officekind.quotes.customer.repository.QuoteRefConfigRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/quote-ref-config")
@CrossOrigin(origins = {
        "https://699db1e4064fec9991497b90--sprightly-vacherin-2274ac.netlify.app",
        "http://localhost:4200"
})
public class QuoteRefConfigController {

    private final QuoteRefConfigRepository configRepository;
    private final SecurityHelper securityHelper;

    public QuoteRefConfigController(QuoteRefConfigRepository configRepository,
                                    SecurityHelper securityHelper) {
        this.configRepository = configRepository;
        this.securityHelper   = securityHelper;
    }

    @GetMapping
    public ResponseEntity<QuoteRefConfig> getConfig() {
        String tenantId = securityHelper.getCurrentTenantId();
        QuoteRefConfig config = configRepository.findByTenantId(tenantId)
                .orElseGet(() -> defaultConfig(tenantId));
        return ResponseEntity.ok(config);
    }

    @PostMapping
    public ResponseEntity<QuoteRefConfig> saveConfig(@RequestBody QuoteRefConfig config) {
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

        return ResponseEntity.ok(configRepository.save(existing));
    }

    private QuoteRefConfig defaultConfig(String tenantId) {
        QuoteRefConfig c = new QuoteRefConfig();
        c.setTenantId(tenantId);
        return c;
    }
}
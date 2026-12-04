package com.officekind.quotes.terms;

import com.adventsys.platform.dto.ApiResponse;
import com.adventsys.platform.exception.ResourceNotFoundException;
import com.officekind.quotes.config.SecurityHelper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Named sets of clauses a salesperson can drop onto a quote in one go.
 *
 * <p>Answers with the {@link ApiResponse} envelope and catches nothing; a clause id the tenant
 * cannot see is a {@code ResourceNotFoundException}, which platform-core's handler turns into a
 * 404 naming it. The previous version answered a bodiless 404 for any {@code RuntimeException},
 * so "you sent an id I cannot read" and "something broke" looked the same.
 */
@RestController
@RequestMapping("/api/tc/templates")
// CORS is one decision for the whole service, in SecurityConfig. The @CrossOrigin that was here
// named a Netlify deploy preview of the old standalone app.
public class TcTemplateController {

    private final TcTemplateRepository tcTemplateRepository;
    private final TcLibraryRepository tcLibraryRepository;
    private final SecurityHelper securityHelper;

    public TcTemplateController(TcTemplateRepository tcTemplateRepository,
                                TcLibraryRepository tcLibraryRepository,
                                SecurityHelper securityHelper) {
        this.tcTemplateRepository = tcTemplateRepository;
        this.tcLibraryRepository  = tcLibraryRepository;
        this.securityHelper       = securityHelper;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<TcTemplate>>> getAll() {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(
                ApiResponse.ok(tcTemplateRepository.findByTenantIdWithItems(tenantId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<TcTemplate>> getById(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        TcTemplate template = tcTemplateRepository.findByTemplateIdAndTenantIdWithItems(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Terms template", id));
        return ResponseEntity.ok(ApiResponse.ok(template));
    }

    @Transactional
    @PostMapping
    public ResponseEntity<ApiResponse<TcTemplate>> create(@RequestBody Map<String, Object> payload) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        TcTemplate template = new TcTemplate();
        template.setTenantId(tenantId);
        template.setTemplateName((String) payload.get("templateName"));
        template.setCreatedBy(userId);
        template.setUpdatedBy(userId);

        applyTerms(template, payload.get("termIds"), tenantId);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(tcTemplateRepository.save(template)));
    }

    @Transactional
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<TcTemplate>> update(@PathVariable UUID id,
                                                         @RequestBody Map<String, Object> payload) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        TcTemplate template = tcTemplateRepository.findByTemplateIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Terms template", id));

        template.setTemplateName((String) payload.get("templateName"));
        template.setUpdatedBy(userId);

        applyTerms(template, payload.get("termIds"), tenantId);

        return ResponseEntity.ok(ApiResponse.ok(tcTemplateRepository.save(template)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        TcTemplate template = tcTemplateRepository.findByTemplateIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Terms template", id));
        tcTemplateRepository.delete(template);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    /**
     * Replaces the template's clauses with the ones named, in the order given.
     *
     * <p>A null {@code termIds} leaves the existing clauses alone — renaming a template should not
     * empty it. An empty list does empty it, which is the only way to say "no clauses". Each id is
     * read through the tenant-scoped finder, so a clause belonging to someone else is a 404 rather
     * than a quietly skipped line.
     */
    private void applyTerms(TcTemplate template, Object termIdsRaw, String tenantId) {
        if (!(termIdsRaw instanceof List<?> termIds)) {
            return;
        }
        template.getTemplateItems().clear();
        for (Object raw : termIds) {
            UUID termId = UUID.fromString(raw.toString());
            TcLibrary term = tcLibraryRepository.findByTermIdAndTenantId(termId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Term", termId));
            template.addTerm(term);
        }
    }
}

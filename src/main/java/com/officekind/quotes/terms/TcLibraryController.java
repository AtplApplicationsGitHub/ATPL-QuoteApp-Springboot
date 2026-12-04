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
import java.util.UUID;

/**
 * The terms-and-conditions library: types, and the clauses filed under them.
 *
 * <p>Answers with the {@link ApiResponse} envelope and catches nothing — exceptions reach
 * platform-core's handler, which knows that a {@code ResourceNotFoundException} is a 404. The
 * previous version caught {@code RuntimeException} and answered 404 for it, so a null pointer in
 * here told the caller the term did not exist.
 */
@RestController
@RequestMapping("/api/tc")
// CORS is one decision for the whole service, in SecurityConfig. The @CrossOrigin that was here
// named a Netlify deploy preview of the old standalone app.
public class TcLibraryController {

    private final TcLibraryRepository tcLibraryRepository;
    private final TcTypeRepository tcTypeRepository;
    private final SecurityHelper securityHelper;

    public TcLibraryController(TcLibraryRepository tcLibraryRepository,
                               TcTypeRepository tcTypeRepository,
                               SecurityHelper securityHelper) {
        this.tcLibraryRepository = tcLibraryRepository;
        this.tcTypeRepository    = tcTypeRepository;
        this.securityHelper      = securityHelper;
    }

    // ── TYPES ──────────────────────────────────────────

    @GetMapping("/types")
    public ResponseEntity<ApiResponse<List<TcType>>> getAllTypes() {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(ApiResponse.ok(tcTypeRepository.findByTenantId(tenantId)));
    }

    @PostMapping("/types")
    public ResponseEntity<ApiResponse<TcType>> createType(@RequestBody TcType tcType) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        tcType.setTenantId(tenantId);
        tcType.setCreatedBy(userId);
        tcType.setUpdatedBy(userId);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(tcTypeRepository.save(tcType)));
    }

    @DeleteMapping("/types/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteType(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        TcType type = tcTypeRepository.findByTypeIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Terms type", id));
        tcTypeRepository.delete(type);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    // ── TERMS ──────────────────────────────────────────

    @GetMapping("/terms")
    public ResponseEntity<ApiResponse<List<TcLibrary>>> getAllTerms() {
        String tenantId = securityHelper.getCurrentTenantId();
        return ResponseEntity.ok(ApiResponse.ok(
                tcLibraryRepository.findByTenantIdWithTypeOrderBySortOrderAsc(tenantId)));
    }

    @PostMapping("/terms")
    public ResponseEntity<ApiResponse<TcLibrary>> createTerm(@RequestBody TcLibrary term) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        term.setTenantId(tenantId);
        term.setCreatedBy(userId);
        term.setUpdatedBy(userId);

        if (term.getTcType() == null || term.getTcType().getTypeId() == null) {
            // A clause with no type still has to be filable, so the tenant gets a General type the
            // first time one arrives without one.
            TcType generalType = tcTypeRepository.findByTypeNameAndTenantId("General", tenantId)
                    .orElseGet(() -> {
                        TcType t = new TcType();
                        t.setTypeName("General");
                        t.setTenantId(tenantId);
                        t.setCreatedBy(userId);
                        t.setUpdatedBy(userId);
                        return tcTypeRepository.save(t);
                    });
            term.setTcType(generalType);
        } else {
            term.setTcType(requireType(term.getTcType().getTypeId(), tenantId));
        }

        if (term.getSortOrder() == null) {
            term.setSortOrder((int) tcLibraryRepository.countByTenantId(tenantId) + 1);
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(tcLibraryRepository.save(term)));
    }

    @PutMapping("/terms/{id}")
    public ResponseEntity<ApiResponse<TcLibrary>> updateTerm(@PathVariable UUID id,
                                                            @RequestBody TcLibrary term) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        TcLibrary existing = tcLibraryRepository.findByTermIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Term", id));

        existing.setTermText(term.getTermText());
        existing.setUpdatedBy(userId);

        if (term.getSortOrder() != null) {
            existing.setSortOrder(term.getSortOrder());
        }

        if (term.getTcType() != null && term.getTcType().getTypeId() != null) {
            existing.setTcType(requireType(term.getTcType().getTypeId(), tenantId));
        } else {
            existing.setTcType(null);
        }

        return ResponseEntity.ok(ApiResponse.ok(tcLibraryRepository.save(existing)));
    }

    @DeleteMapping("/terms/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteTerm(@PathVariable UUID id) {
        String tenantId = securityHelper.getCurrentTenantId();
        TcLibrary term = tcLibraryRepository.findByTermIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Term", id));
        tcLibraryRepository.delete(term);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    // ── REORDER ────────────────────────────────────────

    /** What the drag-and-drop list sends back: every moved clause and its new position. */
    public static class ReorderItem {
        public String termId;
        public Integer sortOrder;
    }

    @Transactional
    @PutMapping("/terms/reorder")
    public ResponseEntity<ApiResponse<Void>> reorderTerms(@RequestBody List<ReorderItem> items) {
        String tenantId = securityHelper.getCurrentTenantId();
        UUID userId = securityHelper.getCurrentUserId();

        for (ReorderItem item : items) {
            UUID termId = UUID.fromString(item.termId);
            // A term the tenant cannot see is skipped rather than refused: reordering is a whole
            // list at a time, and one stale id in the payload should not lose the other moves.
            tcLibraryRepository.findByTermIdAndTenantId(termId, tenantId).ifPresent(term -> {
                term.setSortOrder(item.sortOrder);
                term.setUpdatedBy(userId);
                tcLibraryRepository.save(term);
            });
        }
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    private TcType requireType(UUID typeId, String tenantId) {
        return tcTypeRepository.findByTypeIdAndTenantId(typeId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Terms type", typeId));
    }
}

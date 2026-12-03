package com.officekind.quotes.customer.controller;

import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.customer.entity.TcLibrary;
import com.officekind.quotes.customer.entity.TcType;
import com.officekind.quotes.customer.repository.TcLibraryRepository;
import com.officekind.quotes.customer.repository.TcTypeRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/tc")
@CrossOrigin(origins = {
        "https://699db1e4064fec9991497b90--sprightly-vacherin-2274ac.netlify.app",
        "http://localhost:4200"
})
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
    public ResponseEntity<List<TcType>> getAllTypes() {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            List<TcType> types = tcTypeRepository.findByTenantId(tenantId);
            return ResponseEntity.ok(types);
        } catch (Exception e) {
            System.err.println("❌ Error fetching types: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @PostMapping("/types")
    public ResponseEntity<TcType> createType(@RequestBody TcType tcType) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            tcType.setTenantId(tenantId);
            tcType.setCreatedBy(userId);
            tcType.setUpdatedBy(userId);

            TcType saved = tcTypeRepository.save(tcType);
            return new ResponseEntity<>(saved, HttpStatus.CREATED);
        } catch (Exception e) {
            System.err.println("❌ Error creating type: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @DeleteMapping("/types/{id}")
    public ResponseEntity<Void> deleteType(@PathVariable UUID id) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();

            TcType type = tcTypeRepository.findByTypeIdAndTenantId(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Type not found"));

            tcTypeRepository.delete(type);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (RuntimeException e) {
            System.err.println("❌ Error deleting type: " + e.getMessage());
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            System.err.println("❌ Error deleting type: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    // ── TERMS ──────────────────────────────────────────

    @GetMapping("/terms")
    public ResponseEntity<List<TcLibrary>> getAllTerms() {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            List<TcLibrary> terms = tcLibraryRepository.findByTenantIdWithTypeOrderBySortOrderAsc(tenantId);
            return ResponseEntity.ok(terms);
        } catch (Exception e) {
            System.err.println("❌ Error fetching terms: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @PostMapping("/terms")
    public ResponseEntity<TcLibrary> createTerm(@RequestBody TcLibrary term) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            term.setTenantId(tenantId);
            term.setCreatedBy(userId);
            term.setUpdatedBy(userId);

            if (term.getTcType() == null || term.getTcType().getTypeId() == null) {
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
                TcType type = tcTypeRepository.findByTypeIdAndTenantId(term.getTcType().getTypeId(), tenantId)
                        .orElseThrow(() -> new RuntimeException("Type not found"));
                term.setTcType(type);
            }

            if (term.getSortOrder() == null) {
                int maxOrder = (int) tcLibraryRepository.countByTenantId(tenantId);
                term.setSortOrder(maxOrder + 1);
            }

            TcLibrary saved = tcLibraryRepository.save(term);
            return new ResponseEntity<>(saved, HttpStatus.CREATED);
        } catch (Exception e) {
            System.err.println("❌ Error creating term: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @PutMapping("/terms/{id}")
    public ResponseEntity<TcLibrary> updateTerm(@PathVariable UUID id, @RequestBody TcLibrary term) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            TcLibrary existing = tcLibraryRepository.findByTermIdAndTenantId(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Term not found"));

            existing.setTermText(term.getTermText());
            existing.setUpdatedBy(userId);

            if (term.getSortOrder() != null) {
                existing.setSortOrder(term.getSortOrder());
            }

            if (term.getTcType() != null && term.getTcType().getTypeId() != null) {
                TcType type = tcTypeRepository.findByTypeIdAndTenantId(term.getTcType().getTypeId(), tenantId)
                        .orElseThrow(() -> new RuntimeException("Type not found"));
                existing.setTcType(type);
            } else {
                existing.setTcType(null);
            }

            TcLibrary updated = tcLibraryRepository.save(existing);
            return ResponseEntity.ok(updated);
        } catch (RuntimeException e) {
            System.err.println("❌ Error updating term: " + e.getMessage());
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            System.err.println("❌ Error updating term: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @DeleteMapping("/terms/{id}")
    public ResponseEntity<Void> deleteTerm(@PathVariable UUID id) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();

            TcLibrary term = tcLibraryRepository.findByTermIdAndTenantId(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Term not found"));

            tcLibraryRepository.delete(term);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (RuntimeException e) {
            System.err.println("❌ Error deleting term: " + e.getMessage());
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            System.err.println("❌ Error deleting term: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    // ── REORDER ────────────────────────────────────────

    static class ReorderItem {
        public String termId;
        public Integer sortOrder;
    }
    @Transactional
    @PutMapping("/terms/reorder")
    public ResponseEntity<Void> reorderTerms(@RequestBody List<ReorderItem> items) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            for (ReorderItem item : items) {
                UUID termId = UUID.fromString(item.termId);
                tcLibraryRepository.findByTermIdAndTenantId(termId, tenantId).ifPresent(term -> {
                    term.setSortOrder(item.sortOrder);
                    term.setUpdatedBy(userId);
                    tcLibraryRepository.save(term);
                });
            }
            return ResponseEntity.ok().build();
        } catch (Exception e) {
            System.err.println("❌ Error reordering terms: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
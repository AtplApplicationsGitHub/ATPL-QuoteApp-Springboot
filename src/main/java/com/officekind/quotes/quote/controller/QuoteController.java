package com.officekind.quotes.quote.controller;
import org.springframework.transaction.annotation.Transactional;
import com.officekind.quotes.config.BrevoEmailService;
import com.officekind.quotes.config.SecurityHelper;
import com.officekind.quotes.config.QuotesProperties;
import lombok.extern.slf4j.Slf4j;
import com.officekind.quotes.platform.PlatformClient;
import com.officekind.quotes.platform.PlatformUser;
import com.officekind.quotes.quote.entity.QuoteDetail;
import com.officekind.quotes.quote.entity.QuoteHeader;
import com.officekind.quotes.quote.entity.QuoteTermsCondition;
import com.officekind.quotes.quote.repository.QuoteHeaderRepository;
import com.officekind.quotes.quote.service.QuoteService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/quotes")
@Slf4j
// The @CrossOrigin that used to be here listed a Netlify deploy-preview URL and localhost:4200.
// CORS is one decision for the whole service now, in SecurityConfig, from quotes.cors.allowed-origins.
public class QuoteController {

    private final QuoteService quoteService;
    private final QuoteHeaderRepository quoteHeaderRepository;
    private final BrevoEmailService brevoEmailService;
    private final PlatformClient platformClient;
    private final QuotesProperties quotesProperties;
    private final SecurityHelper securityHelper;

    public QuoteController(QuoteService quoteService,
                           QuoteHeaderRepository quoteHeaderRepository,
                           BrevoEmailService brevoEmailService,
                           PlatformClient platformClient,
                           QuotesProperties quotesProperties,
                           SecurityHelper securityHelper) {
        this.quoteService           = quoteService;
        this.quoteHeaderRepository  = quoteHeaderRepository;
        this.brevoEmailService      = brevoEmailService;
        this.platformClient         = platformClient;
        this.quotesProperties       = quotesProperties;
        this.securityHelper         = securityHelper;
    }

    @GetMapping
    public ResponseEntity<List<QuoteHeader>> getAllQuotes() {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            List<QuoteHeader> quotes = quoteService.getAllQuotes(tenantId);
            return new ResponseEntity<>(quotes, HttpStatus.OK);
        } catch (Exception e) {
            System.err.println("❌ Error fetching quotes: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<QuoteHeader> getQuoteById(@PathVariable UUID id) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            Optional<QuoteHeader> quote = quoteService.getQuoteById(id, tenantId);
            return quote.map(value -> new ResponseEntity<>(value, HttpStatus.OK))
                    .orElseGet(() -> new ResponseEntity<>(HttpStatus.NOT_FOUND));
        } catch (Exception e) {
            System.err.println("❌ Error fetching quote: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/ref/{quoteRef}")
    public ResponseEntity<QuoteHeader> getQuoteByRef(@PathVariable String quoteRef) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            Optional<QuoteHeader> quote = quoteService.getQuoteByRef(quoteRef, tenantId);
            return quote.map(value -> new ResponseEntity<>(value, HttpStatus.OK))
                    .orElseGet(() -> new ResponseEntity<>(HttpStatus.NOT_FOUND));
        } catch (Exception e) {
            System.err.println("❌ Error fetching quote by ref: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/customer/{customerId}")
    public ResponseEntity<List<QuoteHeader>> getQuotesByCustomerId(@PathVariable UUID customerId) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            List<QuoteHeader> quotes = quoteService.getQuotesByCustomerId(customerId, tenantId);
            return new ResponseEntity<>(quotes, HttpStatus.OK);
        } catch (Exception e) {
            System.err.println("❌ Error fetching quotes by customer: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/next-ref")
    public ResponseEntity<String> getNextQuoteRef() {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            String nextRef = quoteService.peekNextQuoteRef(tenantId);
            return ResponseEntity.ok(nextRef);
        } catch (Exception e) {
            System.err.println("❌ Error generating quote ref: " + e.getMessage());
            return ResponseEntity.status(500).body("Error generating reference");
        }
    }

    @PostMapping
    public ResponseEntity<QuoteHeader> createQuote(@RequestBody QuoteHeader quoteHeader) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();
            QuoteHeader createdQuote = quoteService.createQuote(quoteHeader, tenantId, userId);
            return new ResponseEntity<>(createdQuote, HttpStatus.CREATED);
        } catch (Exception e) {
            System.err.println("❌ Error creating quote: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<QuoteHeader> updateQuote(@PathVariable UUID id,
                                                   @RequestBody QuoteHeader quoteHeader) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();
            QuoteHeader updatedQuote = quoteService.updateQuote(id, quoteHeader, tenantId, userId);
            return new ResponseEntity<>(updatedQuote, HttpStatus.OK);
        } catch (RuntimeException e) {
            System.err.println("❌ Error updating quote: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            System.err.println("❌ Error updating quote: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PutMapping("/{id}/terms")
    public ResponseEntity<Void> updateQuoteTerms(@PathVariable UUID id,
                                                 @RequestBody List<QuoteTermsCondition> terms) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();
            quoteService.updateQuoteTerms(id, terms, tenantId, userId);
            return new ResponseEntity<>(HttpStatus.OK);
        } catch (Exception e) {
            System.err.println("❌ Error updating quote terms: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
    @Transactional
    @PutMapping("/{id}/submit")
    public ResponseEntity<?> submitForApproval(@PathVariable UUID id,
                                               @RequestBody Map<String, String> payload) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Quote not found"));

            quote.setApprovalStatus("PENDING");
            quote.setUpdatedBy(userId);
            quoteHeaderRepository.save(quote);

            // Notify whoever may approve. The old code read a local app_role row literally named
            // "Quote Approver"; the platform has a fixed set of roles and no such name, so which
            // one counts is configuration. An empty result is logged, never fatal — a quote must
            // still submit when nobody can be addressed.
            String approverRole = quotesProperties.getApproverRole();
            List<PlatformUser> approvers = platformClient.usersWithRole(approverRole);
            if (approvers.isEmpty()) {
                log.warn("Quote {} submitted, but no {} users were found to notify in tenant {}",
                        quote.getQuoteRef(), approverRole, tenantId);
            }
            for (PlatformUser approver : approvers) {
                if (approver.getEmail() != null && !approver.getEmail().isBlank()) {
                    String name = approver.getDisplayName() != null ? approver.getDisplayName() : "there";
                    String subject = "Quote " + quote.getQuoteRef() + " submitted for approval";
                    String html = "<p>Hi " + name + ",</p>"
                            + "<p>Quote <strong>" + quote.getQuoteRef() + "</strong> has been submitted for your approval.</p>"
                            + "<p>Customer: " + (quote.getCustomerName() != null ? quote.getCustomerName() : "—") + "<br>"
                            + "Total Value: " + quote.getCurrency() + " " + quote.getTotalValue() + "</p>"
                            + "<p>Please log in to OK Quotes to review.</p>";
                    brevoEmailService.sendEmail(approver.getEmail(), name, subject, html);
                }
            }

            return ResponseEntity.ok(quote);
        } catch (Exception e) {
            System.err.println("❌ Error submitting quote: " + e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
    @Transactional
    @PutMapping("/{id}/approve")
    public ResponseEntity<?> approveQuote(@PathVariable UUID id,
                                          @RequestBody Map<String, String> payload) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Quote not found"));

            quote.setApprovalStatus("APPROVED");
            quote.setApprovedBy(payload.get("approvedBy"));
            quote.setUpdatedBy(userId);
            quoteHeaderRepository.save(quote);

            if (quote.getCreatedBy() != null) {
                platformClient.getUser(quote.getCreatedBy()).ifPresent(creator -> {
                    if (creator.getEmail() != null && !creator.getEmail().isBlank()) {
                        String subject = "Quote " + quote.getQuoteRef() + " has been APPROVED ✅";
                        String html = "<p>Hi " + creatorName(creator) + ",</p>"
                                + "<p>Your quote <strong>" + quote.getQuoteRef() + "</strong> has been <strong style='color:green'>approved</strong>.</p>"
                                + "<p>Customer: " + (quote.getCustomerName() != null ? quote.getCustomerName() : "—") + "<br>"
                                + "Total Value: " + quote.getCurrency() + " " + quote.getTotalValue() + "</p>";
                        brevoEmailService.sendEmail(creator.getEmail(), creatorName(creator), subject, html);
                    }
                });
            }

            return ResponseEntity.ok(quote);
        } catch (Exception e) {
            System.err.println("❌ Error approving quote: " + e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }
    @Transactional
    @PutMapping("/{id}/reject")
    public ResponseEntity<?> rejectQuote(@PathVariable UUID id,
                                         @RequestBody Map<String, String> payload) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();

            QuoteHeader quote = quoteService.getQuoteById(id, tenantId)
                    .orElseThrow(() -> new RuntimeException("Quote not found"));

            quote.setApprovalStatus("REJECTED");
            quote.setApprovedBy(payload.get("approvedBy"));
            quote.setRejectionReason(payload.get("rejectionReason"));
            quote.setUpdatedBy(userId);
            quoteHeaderRepository.save(quote);

            if (quote.getCreatedBy() != null) {
                platformClient.getUser(quote.getCreatedBy()).ifPresent(creator -> {
                    if (creator.getEmail() != null && !creator.getEmail().isBlank()) {
                        String subject = "Quote " + quote.getQuoteRef() + " has been REJECTED ❌";
                        String html = "<p>Hi " + creatorName(creator) + ",</p>"
                                + "<p>Your quote <strong>" + quote.getQuoteRef() + "</strong> has been <strong style='color:red'>rejected</strong>.</p>"
                                + "<p>Reason: " + payload.get("rejectionReason") + "</p>"
                                + "<p>Customer: " + (quote.getCustomerName() != null ? quote.getCustomerName() : "—") + "<br>"
                                + "Total Value: " + quote.getCurrency() + " " + quote.getTotalValue() + "</p>";
                        brevoEmailService.sendEmail(creator.getEmail(), creatorName(creator), subject, html);
                    }
                });
            }

            return ResponseEntity.ok(quote);
        } catch (Exception e) {
            System.err.println("❌ Error rejecting quote: " + e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteQuote(@PathVariable UUID id) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            quoteService.deleteQuote(id, tenantId);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (RuntimeException e) {
            System.err.println("❌ Error deleting quote: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            System.err.println("❌ Error deleting quote: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PostMapping("/detail")
    public ResponseEntity<QuoteDetail> addQuoteDetail(@RequestBody QuoteDetail quoteDetail) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();
            QuoteDetail addedDetail = quoteService.addQuoteDetail(quoteDetail, tenantId, userId);
            return new ResponseEntity<>(addedDetail, HttpStatus.CREATED);
        } catch (RuntimeException e) {
            System.err.println("❌ Error adding quote detail: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            System.err.println("❌ Error adding quote detail: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @PutMapping("/detail/{slNo}")
    public ResponseEntity<QuoteDetail> updateQuoteDetail(@PathVariable UUID slNo,
                                                         @RequestBody QuoteDetail quoteDetail) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            UUID userId = securityHelper.getCurrentUserId();
            QuoteDetail updatedDetail = quoteService.updateQuoteDetail(slNo, quoteDetail, tenantId, userId);
            return new ResponseEntity<>(updatedDetail, HttpStatus.OK);
        } catch (RuntimeException e) {
            System.err.println("❌ Error updating quote detail: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            System.err.println("❌ Error updating quote detail: " + e.getMessage());
            e.printStackTrace();
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @DeleteMapping("/detail/{slNo}")
    public ResponseEntity<Void> deleteQuoteDetail(@PathVariable UUID slNo) {
        try {
            String tenantId = securityHelper.getCurrentTenantId();
            quoteService.deleteQuoteDetail(slNo, tenantId);
            return new ResponseEntity<>(HttpStatus.NO_CONTENT);
        } catch (RuntimeException e) {
            System.err.println("❌ Error deleting quote detail: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            System.err.println("❌ Error deleting quote detail: " + e.getMessage());
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /** Platform users have a display name; fall back to something addressable rather than "null". */
    private static String creatorName(PlatformUser user) {
        return (user.getDisplayName() != null && !user.getDisplayName().isBlank())
                ? user.getDisplayName()
                : "there";
    }
}

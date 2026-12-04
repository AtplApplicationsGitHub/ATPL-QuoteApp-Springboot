package com.officekind.quotes.quote.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "quote_header")
public class QuoteHeader {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "quote_id")                         // ✅ removed columnDefinition = "UUID"
    private UUID quoteId;

    @Column(name = "tenant_id", nullable = false)         // ✅ removed columnDefinition = "UUID"
    private String tenantId;

    @Column(name = "quote_ref", length = 50, nullable = false)
    private String quoteRef;

    /**
     * The customer, as the platform party master knows it. Not a relation any more: companies are
     * platform parties shared with CRM and books, not rows this service owns.
     */
    @Column(name = "customer_party_id", nullable = false)
    private UUID customerPartyId;

    /**
     * What the quotation said about the customer when it was written.
     *
     * <p>A snapshot, not a lookup, for the same reason books snapshots party details onto an
     * invoice: a document that was sent on a date has to keep reading the way it was sent, however
     * the party master changes afterwards. The name and country are filled from the party on save;
     * the address block is the quote's own, because the platform's party endpoints expose identity
     * and country but no postal address, and a quotation has to print one.
     */
    @Column(name = "customer_name", nullable = false, length = 255)
    private String customerName;

    @Column(name = "customer_country_code", length = 2)
    private String customerCountryCode;

    @Column(name = "customer_address1", length = 255)
    private String customerAddress1;

    @Column(name = "customer_address2", length = 255)
    private String customerAddress2;

    @Column(name = "customer_city", length = 255)
    private String customerCity;

    @Column(name = "customer_state_province", length = 255)
    private String customerStateProvince;

    @Column(name = "customer_email", length = 255)
    private String customerEmail;

    @Column(name = "quote_date", nullable = false)
    private LocalDate quoteDate;

    @Column(name = "currency", length = 10)
    private String currency = "INR";

    @Column(name = "approval_status", length = 20)
    private String approvalStatus = "DRAFT";

    @Column(name = "submitted_by", length = 100)
    private String submittedBy;

    @Column(name = "approved_by", length = 100)
    private String approvedBy;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "total_quantity")
    private Integer totalQuantity = 0;

    @Column(name = "total_value", precision = 15, scale = 2)
    private BigDecimal totalValue;

    /** After this date the quote may not be accepted. Null means it does not expire. */
    @Column(name = "valid_until")
    private LocalDate validUntil;

    // ── Acceptance, and the hand-off to Books ──────────────────────────────
    //
    // Acceptance is a one-way door: the customer has agreed, and from here Books owns what happens
    // next. The hand-off state is kept apart from it because the two really can disagree — a quote
    // can be accepted and not yet ordered, and that has to be visible rather than guessed at from a
    // missing order number.

    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;

    @Column(name = "accepted_by")
    private UUID acceptedBy;

    /** The sales order Books created. Null until the hand-off succeeds. */
    @Column(name = "books_order_id")
    private UUID booksOrderId;

    @Column(name = "books_order_number", length = 50)
    private String booksOrderNumber;

    @Column(name = "books_ordered_at")
    private LocalDateTime booksOrderedAt;

    /** How many order lines Books could not determine tax for; the order needs finance. */
    @Column(name = "books_incomplete_lines")
    private Integer booksIncompleteLines;

    /** NOT_SENT, SENT or FAILED. */
    @Column(name = "books_handoff_status", length = 20, nullable = false)
    private String booksHandoffStatus = "NOT_SENT";

    /** Why the last attempt failed, for the salesperson to read. Cleared on success. */
    @Column(name = "books_handoff_error", length = 500)
    private String booksHandoffError;

    // Audit fields
    @Column(name = "created_by")                       // ✅ removed columnDefinition = "UUID"
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_datetime", updatable = false)
    private LocalDateTime createdDatetime;

    @Column(name = "updated_by")                       // ✅ removed columnDefinition = "UUID"
    private UUID updatedBy;

    @UpdateTimestamp
    @Column(name = "updated_datetime")
    private LocalDateTime updatedDatetime;

    @OneToMany(mappedBy = "quoteHeader", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "quoteHeader"})
    private List<QuoteDetail> quoteDetails = new ArrayList<>(); // ✅ changed EAGER → LAZY (default)

    @OneToMany(mappedBy = "quoteHeader", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "quoteHeader"})
    private Set<QuoteTermsCondition> quoteTermsConditions = new HashSet<>(); // ✅ changed EAGER → LAZY (default)

    // ✅ kept @Transient for incoming terms from frontend
    @Transient
    @JsonProperty("incomingTerms")
    private List<QuoteTermsCondition> incomingTerms;

    public QuoteHeader(String tenantId, String quoteRef, UUID customerPartyId, String customerName,
                       LocalDate quoteDate, Integer totalQuantity, BigDecimal totalValue) {
        this.tenantId = tenantId;
        this.quoteRef = quoteRef;
        this.customerPartyId = customerPartyId;
        this.customerName = customerName;
        this.quoteDate = quoteDate;
        this.totalQuantity = totalQuantity;
        this.totalValue = totalValue;
    }

    /**
     * Kept so existing callers and JSON consumers keep working while the UI moves over. The id is
     * now the platform party's, not a row in a local customer table.
     *
     * @deprecated use {@link #getCustomerPartyId()}; this goes once nothing reads customerId.
     */
    @Deprecated
    public UUID getCustomerId() {
        return customerPartyId;
    }

    // ✅ kept helper methods
    public void addQuoteDetail(QuoteDetail detail) {
        quoteDetails.add(detail);
        detail.setQuoteHeader(this);
    }

    public void removeQuoteDetail(QuoteDetail detail) {
        quoteDetails.remove(detail);
        detail.setQuoteHeader(null);
    }

    @Override
    public String toString() {
        return "QuoteHeader{quoteId=" + quoteId +
                ", quoteRef='" + quoteRef + '\'' +
                ", approvalStatus='" + approvalStatus + '\'' +
                '}';
    }
}
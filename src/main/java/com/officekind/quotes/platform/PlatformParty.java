package com.officekind.quotes.platform;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/**
 * The slice of a platform party a quote needs. The party master is the one record of a company
 * across CRM, Books and here; this service reads it and never writes it.
 *
 * <p>Note what is absent: a postal address. The platform's party endpoints expose identity and
 * country, not an address — crm-api and books read the same endpoints and get the same fields. A
 * quotation has to print an address, so the quote keeps its own; see {@code QuoteHeader}.
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class PlatformParty {
    private UUID id;
    private String displayName;
    private String legalName;
    private String code;
    private String countryCode;
    private boolean active;

    /** What to print on a document: the legal name if there is one, otherwise the display name. */
    public String documentName() {
        return (legalName != null && !legalName.isBlank()) ? legalName : displayName;
    }
}

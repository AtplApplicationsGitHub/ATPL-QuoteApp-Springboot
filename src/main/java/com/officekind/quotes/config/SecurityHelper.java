package com.officekind.quotes.config;

import com.adventsys.platform.context.TenantContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Who is calling, and for which tenant — read from the validated token, never from a header.
 *
 * <p>The shape of this class is unchanged because ninety-odd call sites depend on it. What
 * changed is where the values come from. It used to read {@code X-Org-Id} and {@code X-User-Id}
 * straight off the request and, failing that, return a hard-coded organisation id, which made
 * every quote in the database readable by anyone who could reach the port. Both values now come
 * from the JWT the filter verified, and an absent value is an error rather than a default.
 *
 * <p>{@code getCurrentOrgId()} keeps its name and returns the platform tenant id: in this
 * service's schema {@code org_id} is the column that will be renamed {@code tenant_id}. Renaming
 * it is a migration of its own and is deliberately not bundled here.
 */
@Component
public class SecurityHelper {

    /**
     * The tenant the caller's token is for, as the platform spells it — a string, matching
     * {@code tenant_id varchar} in books and crm-api, so one id means one thing everywhere and
     * the row-level-security policies can compare it to {@code current_setting} without a cast.
     */
    public String getCurrentTenantId() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalStateException(
                    "No tenant on the request. Every endpoint requires a platform token carrying tenantId.");
        }
        return tenantId;
    }

    /**
     * The same tenant, as a UUID, for the tables that still call the column {@code org_id}.
     *
     * @deprecated only the local customer, organization and user tables still use this, and they
     *     are being replaced by platform parties and platform users. Use
     *     {@link #getCurrentTenantId()}; this goes when those tables do.
     */
    @Deprecated
    public UUID getCurrentOrgId() {
        return parse(getCurrentTenantId(), "tenantId");
    }

    /** The authenticated user, from the token's subject. */
    public UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
            throw new IllegalStateException(
                    "No authenticated user on the request. Every endpoint requires a platform token.");
        }
        return parse(auth.getName(), "sub");
    }

    /**
     * A display name for audit columns. The platform's user id is the stable identity; this is
     * only what gets written into {@code created_by}-style fields that hold text.
     */
    public String getCurrentUsername() {
        String user = TenantContext.getCurrentUser();
        return (user == null || user.isBlank()) ? "system" : user;
    }

    private static UUID parse(String value, String claim) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "The token's " + claim + " claim is not a UUID: " + value, e);
        }
    }
}

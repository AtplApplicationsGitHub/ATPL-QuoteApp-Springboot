package com.officekind.quotes.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/** Settings under {@code quotes.*}. */
@Component
@ConfigurationProperties(prefix = "quotes")
@Getter
@Setter
public class QuotesProperties {

    /**
     * The platform role whose holders are emailed when a quote is submitted for approval.
     *
     * <p>Configurable because the old app kept its own {@code app_role} table with a row called
     * "Quote Approver", and the platform's roles are a fixed set — SUPER_ADMIN, ADMIN, HR_MANAGER,
     * MANAGER, EMPLOYEE, MEMBER, VIEWER — none of which means "approves quotes" in so many words.
     * Which one a tenant uses is a deployment's decision, not this service's.
     *
     * <p>MANAGER is the default because approving a discount is a manager's job more often than an
     * administrator's. Set it to ADMIN where approvals sit with the account owner.
     */
    private String approverRole = "MANAGER";

    private Cors cors = new Cors();

    @Getter
    @Setter
    public static class Cors {
        /** Browsers calling this service directly — the CRM UI's Quotes screens. */
        private List<String> allowedOrigins = List.of("http://localhost:4300");
    }
}

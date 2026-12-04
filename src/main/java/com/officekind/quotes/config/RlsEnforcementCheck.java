package com.officekind.quotes.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Says at startup whether row level security is actually doing anything.
 *
 * <p>This exists because of how RLS fails. It does not fail: it is configured, reported as enabled,
 * and silently inert, and every query keeps returning the right rows because the repositories
 * filter by tenant anyway. There are two ways to land there, and both were met while building this:
 *
 * <ul>
 *   <li><strong>The connecting role bypasses it.</strong> A superuser — or any role with
 *       {@code BYPASSRLS} — ignores every policy, and {@code FORCE ROW LEVEL SECURITY} does not
 *       apply to it. The default user in a Postgres container is a superuser, so a service
 *       developed and smoke-tested that way has no isolation at all and no sign of it.</li>
 *   <li><strong>The table's owner is exempt.</strong> PostgreSQL exempts a table's owner from its
 *       own policies unless FORCE is set, and this application owns its tables. crm-api ran with
 *       RLS enabled and unenforced for eleven migrations for exactly that reason.</li>
 * </ul>
 *
 * <p>So the check is: can this role be subject to policies at all, and does every tenant-scoped
 * table have one that is enforced. Both are cheap, both are read-only, and the answer belongs in
 * the startup log next to the port number rather than in someone's head.
 *
 * <p>It warns rather than refuses to start. A local database is usually the container's superuser,
 * and making that fatal would mean either a service nobody can run locally or a flag everybody
 * sets and forgets. A deployment that cares should be reading its logs for this line.
 */
@Component
@Slf4j
public class RlsEnforcementCheck {

    /** The tables V6 protects. A new tenant-scoped table belongs here and in a migration. */
    private static final List<String> TENANT_TABLES = List.of(
            "quote_header", "quote_details", "quote_terms_conditions", "quote_ref_config",
            "tc_type", "tc_library", "tc_template", "tc_template_item");

    private final JdbcTemplate jdbcTemplate;

    public RlsEnforcementCheck(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        try {
            checkRole();
            checkTables();
        } catch (Exception e) {
            // A failed check must not stop a service that is otherwise healthy; not knowing is
            // still worth saying out loud.
            log.warn("Could not verify row level security: {}", e.getMessage());
        }
    }

    private void checkRole() {
        Boolean bypasses = jdbcTemplate.queryForObject(
                "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user",
                Boolean.class);
        String user = jdbcTemplate.queryForObject("SELECT current_user", String.class);

        if (Boolean.TRUE.equals(bypasses)) {
            log.warn("Row level security is NOT in effect: the database role '{}' is a superuser or "
                    + "has BYPASSRLS, and such a role ignores every policy. Tenant isolation is "
                    + "resting entirely on the repositories' own filters. Connect as a role created "
                    + "with NOSUPERUSER NOBYPASSRLS that owns the quotes schema.", user);
        } else {
            log.info("Row level security is in effect for database role '{}'", user);
        }
    }

    private void checkTables() {
        List<String> unprotected = jdbcTemplate.query(
                """
                SELECT c.relname
                  FROM pg_class c
                  JOIN pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = current_schema()
                   AND c.relkind = 'r'
                   AND c.relname = ANY (?)
                   AND NOT (c.relrowsecurity AND c.relforcerowsecurity
                            AND EXISTS (SELECT 1 FROM pg_policy p WHERE p.polrelid = c.oid))
                 ORDER BY c.relname
                """,
                ps -> ps.setArray(1, ps.getConnection()
                        .createArrayOf("text", TENANT_TABLES.toArray())),
                (rs, i) -> rs.getString(1));

        if (!unprotected.isEmpty()) {
            // A migration bug, not a deployment one: a table listed as tenant-scoped that has no
            // enforced policy. Louder than the role warning, because no configuration fixes it.
            log.error("These tenant-scoped tables have no enforced row level security policy: {}. "
                    + "A migration is missing ENABLE, FORCE or the tenant_isolation policy.",
                    String.join(", ", unprotected));
        }
    }
}

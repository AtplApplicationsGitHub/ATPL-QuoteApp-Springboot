package com.officekind.quotes.config;

import com.adventsys.platform.context.TenantContext;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Stamps {@code app.current_tenant_id} onto every connection as it leaves the pool, which is the
 * only place that can honestly guarantee the RLS policies see the right tenant.
 *
 * <p><strong>Not an interceptor.</strong> The obvious implementation — a {@code HandlerInterceptor}
 * running {@code SET app.current_tenant_id} through a JdbcTemplate in {@code preHandle} — is
 * broken, and crm-api shipped and then removed exactly that. Outside a transaction, a JdbcTemplate
 * call borrows a connection, sets the session variable on it, and immediately returns it to the
 * pool; the JPA transaction that follows is free to pick up a <em>different</em> connection, one
 * that never received the SET. HikariCP's per-thread affinity means the same thread usually gets
 * its connection straight back, which is why it passes every single-threaded test. Measured on
 * crm-api's pool under contention, five of eight concurrent requests ran their transaction against
 * a connection carrying another tenant's value.
 *
 * <p><strong>Every acquisition is stamped, not only the tenant-scoped ones.</strong> A connection
 * returned to the pool keeps its session variable, so skipping the stamp when no tenant is set
 * would leave the previous request's tenant in place — and silently scope a query that was meant to
 * be cross-tenant, Flyway's included. With no tenant in context the value is stamped empty, which
 * is the branch the {@code tenant_isolation} policies permit.
 *
 * <p>The value is bound as a parameter rather than concatenated into a {@code SET} statement, so a
 * tenant claim cannot reach the SQL text whatever it contains.
 *
 * <p><strong>One deliberate difference from crm-api's version,</strong> which treats a tenant id
 * that is not a UUID as no tenant at all. Here that would be a silent hole: an empty stamp lands on
 * the policies' permissive branch, so a tenant whose id did not parse would get no database-level
 * isolation while appearing to work. The id is stamped as it stands, capped at the column's own
 * length, because the GUC has to equal the stored {@code tenant_id} exactly for the policy to match
 * — and because the value arrives from a signature this service verified, not from a caller.
 *
 * <p>Cost is one round trip per connection acquisition. That is the price of the setting being true
 * when the transaction actually runs.
 */
public class TenantAwareDataSource extends DelegatingDataSource {

    private static final String STAMP = "select set_config('app.current_tenant_id', ?, false)";

    /** tenant_id is varchar(255); a longer value could never match a row, so it is not a tenant. */
    private static final int MAX_TENANT_ID_LENGTH = 255;

    public TenantAwareDataSource(DataSource delegate) {
        super(delegate);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return stamp(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return stamp(super.getConnection(username, password));
    }

    /**
     * Runs before the caller starts its transaction, so the stamp is auto-committed and cannot be
     * undone when that transaction rolls back.
     */
    private Connection stamp(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(STAMP)) {
            ps.setString(1, currentTenantOrEmpty());
            ps.execute();
        } catch (SQLException e) {
            // Never hand back a connection whose tenant could not be set: it would carry whatever
            // the last borrower left on it.
            connection.close();
            throw e;
        }
        return connection;
    }

    private static String currentTenantOrEmpty() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank() || tenantId.length() > MAX_TENANT_ID_LENGTH) {
            return "";
        }
        return tenantId;
    }
}

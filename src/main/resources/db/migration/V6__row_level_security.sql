-- Row level security on every tenant-scoped table, enabled and enforced in one migration.
--
-- V2 gave these tables a tenant_id and said RLS would follow "with the interceptor". This is that,
-- and it arrives with the interceptor because enabling it first would have meant every query
-- returning nothing: the policies read app.current_tenant_id, and until something set that on the
-- connection the only rows visible would have been none.
--
-- ENABLE and FORCE together, deliberately. PostgreSQL exempts a table's OWNER from that table's
-- own policies unless FORCE ROW LEVEL SECURITY is also set, and this application owns the tables
-- it is supposedly isolated by — the same database user backs the datasource and Flyway. crm-api
-- learned this the expensive way: it ran ENABLE and created the policies in V1, and RLS was
-- enabled and completely unenforced until V12 added FORCE eleven migrations later. Nothing leaked
-- there, because every repository filters by tenant anyway, which is exactly why nobody noticed.
-- Splitting them here would reproduce a bug whose whole character is that it looks like it works.
--
-- The null-or-empty branch is the escape hatch, not an oversight:
--     current_setting('app.current_tenant_id', true) IS NULL OR ... = ''
-- With no tenant in context TenantAwareDataSource stamps the value empty, and that branch is what
-- keeps Flyway itself working — including this migration. Every request path sets a tenant before
-- it reaches a repository (SecurityHelper refuses to answer without one, and the JWT filter
-- refuses a token that carries none), so in this service the hatch is for migrations and nothing
-- else. It is still a hatch: any future code that reaches the database with no tenant in context
-- sees every tenant's rows, and that is a thing to remember when adding a background job.
--
-- Writes are covered without a separate clause. None of these policies declares WITH CHECK, so
-- PostgreSQL reuses the USING expression for it, which makes a cross-tenant INSERT or UPDATE an
-- error rather than a silent write.
--
-- ROLLBACK: reversible, no data change, a brief ACCESS EXCLUSIVE lock per table. To undo without
-- reverting the migration, as the table owner:
--     ALTER TABLE quotes.<table> NO FORCE ROW LEVEL SECURITY;
--     DROP POLICY tenant_isolation ON quotes.<table>;
--     ALTER TABLE quotes.<table> DISABLE ROW LEVEL SECURITY;
-- Dropping FORCE alone is enough to restore owner access if that is all that is wanted.

DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'quote_header',
        'quote_details',
        'quote_terms_conditions',
        'quote_ref_config',
        'tc_type',
        'tc_library',
        'tc_template',
        'tc_template_item'
    ]
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I USING ('
            || 'current_setting(''app.current_tenant_id'', true) IS NULL '
            || 'OR current_setting(''app.current_tenant_id'', true) = '''' '
            || 'OR tenant_id = current_setting(''app.current_tenant_id'', true))', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
    END LOOP;
END $$;

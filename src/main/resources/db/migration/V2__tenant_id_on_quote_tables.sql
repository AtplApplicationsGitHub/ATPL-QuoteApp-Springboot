-- org_id becomes tenant_id on the tables that survive the platform migration.
--
-- These eight tables are the ones OK Quotes keeps: the quote itself and the terms-and-conditions
-- library. The customer, organization, app_user, app_role, user_org_access and currency tables
-- are not touched here — they duplicate platform-service and are being dropped rather than
-- migrated, and organization.org_id is that table's primary key, not a tenancy column.
--
-- The column is varchar, not uuid, to match tenant_id in books and crm-api. One id spells the
-- same way across the services, and a row-level-security policy can compare it to
-- current_setting('app.current_tenant_id') without a cast.
--
-- Safe as a straight rename because there is no live data: every row is test data (confirmed
-- 2026-12-03). A deployment that did hold real quotes would need the org-to-tenant mapping first.

ALTER TABLE quote_header            RENAME COLUMN org_id TO tenant_id;
ALTER TABLE quote_details           RENAME COLUMN org_id TO tenant_id;
ALTER TABLE quote_terms_conditions  RENAME COLUMN org_id TO tenant_id;
ALTER TABLE tc_library              RENAME COLUMN org_id TO tenant_id;
ALTER TABLE tc_type                 RENAME COLUMN org_id TO tenant_id;
ALTER TABLE tc_template             RENAME COLUMN org_id TO tenant_id;
ALTER TABLE tc_template_item        RENAME COLUMN org_id TO tenant_id;
ALTER TABLE quote_ref_config        RENAME COLUMN org_id TO tenant_id;

ALTER TABLE quote_header            ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE quote_details           ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE quote_terms_conditions  ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE tc_library              ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE tc_type                 ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE tc_template             ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE tc_template_item        ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;
ALTER TABLE quote_ref_config        ALTER COLUMN tenant_id TYPE varchar(255) USING tenant_id::text;

-- A row with no tenant belongs to everyone, which is the bug this whole change exists to stop.
ALTER TABLE quote_header            ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE quote_details           ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE quote_terms_conditions  ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE tc_library              ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE tc_type                 ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE tc_template             ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE tc_template_item        ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE quote_ref_config        ALTER COLUMN tenant_id SET NOT NULL;

-- Every list query filters on the tenant first.
CREATE INDEX IF NOT EXISTS idx_quote_header_tenant           ON quote_header (tenant_id);
CREATE INDEX IF NOT EXISTS idx_quote_details_tenant          ON quote_details (tenant_id);
CREATE INDEX IF NOT EXISTS idx_quote_terms_conditions_tenant ON quote_terms_conditions (tenant_id);
CREATE INDEX IF NOT EXISTS idx_tc_library_tenant             ON tc_library (tenant_id);
CREATE INDEX IF NOT EXISTS idx_tc_type_tenant                ON tc_type (tenant_id);
CREATE INDEX IF NOT EXISTS idx_tc_template_tenant            ON tc_template (tenant_id);
CREATE INDEX IF NOT EXISTS idx_tc_template_item_tenant       ON tc_template_item (tenant_id);
CREATE INDEX IF NOT EXISTS idx_quote_ref_config_tenant       ON quote_ref_config (tenant_id);

-- Row-level security is deliberately NOT enabled here. The policies the other services use read
-- current_setting('app.current_tenant_id'), and nothing sets that on this service's connections
-- yet — enabling RLS before the interceptor exists would make every query return nothing.
-- Isolation today is the repositories' own tenant filters; RLS is the defence in depth that comes
-- with the interceptor, in a later migration.

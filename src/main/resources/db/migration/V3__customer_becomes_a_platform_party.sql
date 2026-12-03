-- The quote points at a platform party and keeps its own snapshot of what it said.
--
-- Companies are platform parties, shared with CRM and books. This service stops owning a customer
-- table, and the local organization, contact and currency tables go with it: an organization is a
-- platform tenant, a contact is a platform contact, and the currency list belongs to the platform's
-- locale configuration, not to a lookup table per app.
--
-- Why a snapshot and not just a foreign key. A quotation that was sent on a date has to keep
-- reading the way it was sent, whatever the party master does afterwards — the same reason books
-- snapshots party details onto an invoice. Name and country are restated from the party whenever
-- the quote is saved; the address block is the quote's own, because the platform's party endpoints
-- expose identity and country and no postal address, and a quotation has to print one.

ALTER TABLE quote_header ADD COLUMN customer_party_id       uuid;
ALTER TABLE quote_header ADD COLUMN customer_name           varchar(255);
ALTER TABLE quote_header ADD COLUMN customer_country_code   varchar(2);
ALTER TABLE quote_header ADD COLUMN customer_address1       varchar(255);
ALTER TABLE quote_header ADD COLUMN customer_address2       varchar(255);
ALTER TABLE quote_header ADD COLUMN customer_city           varchar(255);
ALTER TABLE quote_header ADD COLUMN customer_state_province varchar(255);
ALTER TABLE quote_header ADD COLUMN customer_email          varchar(255);

-- Carry across what the local table held, so the documents still read correctly. The ids will not
-- match platform parties — these rows are test data — but the addresses and names are the only
-- copy of what each quotation printed, and losing them silently would be worse than keeping them.
UPDATE quote_header q
   SET customer_party_id       = c.customer_id,
       customer_name           = c.name,
       customer_country_code   = left(c.country, 2),
       customer_address1       = c.address1,
       customer_address2       = c.address2,
       customer_city           = c.city,
       customer_state_province = c.state_province,
       customer_email          = c.email_id
  FROM customer_details c
 WHERE c.customer_id = q.customer_id;

-- Anything the join missed has no customer at all; a quote with no customer cannot be sent.
UPDATE quote_header
   SET customer_name = 'Unknown customer'
 WHERE customer_name IS NULL;

UPDATE quote_header
   SET customer_party_id = gen_random_uuid()
 WHERE customer_party_id IS NULL;

ALTER TABLE quote_header ALTER COLUMN customer_party_id SET NOT NULL;
ALTER TABLE quote_header ALTER COLUMN customer_name     SET NOT NULL;

ALTER TABLE quote_header DROP COLUMN customer_id;

CREATE INDEX IF NOT EXISTS idx_quote_header_customer_party
    ON quote_header (tenant_id, customer_party_id);

-- The tables this service no longer owns. CASCADE because quote_header's foreign key to
-- customer_details is the only thing pointing in, and it has just been dropped.
DROP TABLE IF EXISTS organization_contact CASCADE;
DROP TABLE IF EXISTS organization        CASCADE;
DROP TABLE IF EXISTS customer_details    CASCADE;
DROP TABLE IF EXISTS currency            CASCADE;
DROP TABLE IF EXISTS user_org_access     CASCADE;

-- app_user and app_role stay for now: QuoteController still reads them to find who to notify when
-- a quote is submitted for approval, and which platform role means "may approve a quote" is an
-- open decision. They go in the migration that answers it.

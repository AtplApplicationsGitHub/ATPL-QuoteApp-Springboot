-- Accepting a quote, and what came back from Books.
--
-- Acceptance is the one-way door in the chain: before it a quote is a document the salesperson can
-- still change, after it the customer has agreed and Books owns what happens next. So the moment
-- and the person are recorded, not just a status string.
--
-- The hand-off state is separate from the acceptance on purpose. A quote can be accepted and not
-- yet ordered — Books might be down, or the tenant's webhook secret might be missing — and that
-- state has to be visible rather than inferred from the absence of an order number. A salesperson
-- looking at an accepted quote with no order needs to see "the hand-off failed, here is why",
-- which is also what makes retrying it a deliberate act rather than a guess.

ALTER TABLE quote_header ADD COLUMN valid_until date;

ALTER TABLE quote_header ADD COLUMN accepted_at timestamp(6);
ALTER TABLE quote_header ADD COLUMN accepted_by uuid;

-- What Books created. Null until the hand-off succeeds; the id and the number both, because the
-- number is what a person quotes on the phone and the id is what the next call uses.
ALTER TABLE quote_header ADD COLUMN books_order_id      uuid;
ALTER TABLE quote_header ADD COLUMN books_order_number  varchar(50);
ALTER TABLE quote_header ADD COLUMN books_ordered_at    timestamp(6);

-- How many lines Books could not determine tax for. Books is the system of record for which ones;
-- this is the count the quote screen needs to say "the order needs finance to finish it".
ALTER TABLE quote_header ADD COLUMN books_incomplete_lines integer;

-- NOT_SENT, SENT, FAILED or ALREADY_ORDERED. The last one is Books refusing because the quote's
-- quantity is already on an order: the order exists and this service missed it, which is a
-- different problem from a hand-off that did not happen, and retrying it can only conflict again.
--
-- Not an enum type: the other OfficeKind services keep status columns as varchar so that adding a
-- value is not a migration that locks the table.
ALTER TABLE quote_header ADD COLUMN books_handoff_status varchar(20) NOT NULL DEFAULT 'NOT_SENT';
ALTER TABLE quote_header ADD COLUMN books_handoff_error  varchar(500);

-- The index behind the only query that matters operationally: what is stuck. Not every row with a
-- status other than SENT — a quote nobody has accepted is NOT_SENT and is not stuck, it is just a
-- quote. What needs a person is a quote the customer has agreed to that Books does not know about.
CREATE INDEX IF NOT EXISTS idx_quote_header_handoff_pending
    ON quote_header (tenant_id, books_handoff_status)
 WHERE approval_status = 'ACCEPTED' AND books_handoff_status <> 'SENT';

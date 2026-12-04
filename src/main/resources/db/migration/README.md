# Migrations

Flyway owns this schema. A tenant column, a dropped table or an RLS policy is a reviewable file
here, not something somebody ran by hand against staging — which is how the schema got into the
state `V1` records.

## The chain

| | |
|---|---|
| `V1__baseline.sql` | the schema as Hibernate built it, before the platform migration — 15 tables |
| `V2__tenant_id_on_quote_tables.sql` | `org_id` becomes a varchar `tenant_id` on the 8 surviving tables |
| `V3__customer_becomes_a_platform_party.sql` | the quote points at a platform party and keeps its own snapshot; the duplicated masters go |
| `V4__drop_local_users.sql` | `app_user` and `app_role` go; approvers come from a platform role |

Seven of `V1`'s tables do not survive to the end. That is deliberate: `V1` is the schema deployed
databases actually have, so the chain can run against one of them, and the later migrations are the
record of what changed.

## Where V1 came from

It was not written by hand. The last pre-migration commit (`63b4e71`) was checked out, its entities
were pointed at an empty database with `ddl-auto=create`, and the result was dumped with
`pg_dump --schema-only`. So it is what the entities asked for, not what anyone remembers asking for
— including the generated constraint names, which are kept because a deployed database already has
them.

## A fresh database builds itself

Point the app at an empty database and `V1`–`V4` run in order; `ddl-auto=validate` then checks the
entities against the result. That path is exercised, not assumed — see the commit that added this
file.

`spring.flyway.baseline-on-migrate` is on for the other case: a database that already holds the
pre-Flyway tables records `V1` as applied and starts at `V2`, rather than failing on a
`CREATE TABLE` that is already there.

Both ways in were run against PostgreSQL 16 and end on the same eight tables — see
*What has actually been run* in `QUOTES-MIGRATION.md`.

## Outstanding

**Row-level security.** The other services back their tenant filters with RLS policies that read
`current_setting('app.current_tenant_id')`. This service has the `tenant_id` columns but no
policies, because nothing sets that variable on its connections yet. Enabling RLS before the
interceptor exists would make every query return nothing, so both arrive together in a later
migration. Until then isolation is the repositories' own tenant filters — correct, but not defence
in depth.

# Migrations

The schema predates Flyway: it was created by Hibernate (`ddl-auto=update`) and has been running
with `ddl-auto=validate` against databases nobody has a create script for.

`V1__baseline.sql` is therefore a **marker, not a create script**, and `spring.flyway.baseline-on-migrate`
is on so an existing database adopts it without being rebuilt. Every change from `V2` onwards is a
real migration.

**Outstanding:** a true baseline. Dump the deployed schema (`pg_dump --schema-only`), check it
against the entities, and replace `V1` with it, so a database can be built from nothing. That needs
a live database to dump, which is why it is not in this change.

## A fresh database does not work yet

Because `V1` is a marker rather than a create script, `V2` onwards only applies to a database that
already has the Hibernate-made tables. Create an empty database and `V2`'s `ALTER TABLE` fails —
and even if it were guarded, the app's `ddl-auto=validate` would then fail against a schema with no
tables.

That is the cost of adopting Flyway without a dump to hand, and it is the reason the real baseline
is the first thing to do once a deployed database is reachable. Until then, develop against a copy
of an existing quote database.

# Migrations

The schema predates Flyway: it was created by Hibernate (`ddl-auto=update`) and has been running
with `ddl-auto=validate` against databases nobody has a create script for.

`V1__baseline.sql` is therefore a **marker, not a create script**, and `spring.flyway.baseline-on-migrate`
is on so an existing database adopts it without being rebuilt. Every change from `V2` onwards is a
real migration.

**Outstanding:** a true baseline. Dump the deployed schema (`pg_dump --schema-only`), check it
against the entities, and replace `V1` with it, so a database can be built from nothing. That needs
a live database to dump, which is why it is not in this change.

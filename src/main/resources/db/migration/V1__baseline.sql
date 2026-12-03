-- Baseline marker for the pre-Flyway schema.
--
-- The tables this application validates against were created by Hibernate before Flyway existed
-- here, so there is no authoritative create script to put in V1. With
-- spring.flyway.baseline-on-migrate=true an existing database records this version and carries on
-- at V2; a brand-new database gets the schema from whatever replaces this file.
--
-- See README.md in this directory: replacing this with a real dump is outstanding work.
SELECT 1;

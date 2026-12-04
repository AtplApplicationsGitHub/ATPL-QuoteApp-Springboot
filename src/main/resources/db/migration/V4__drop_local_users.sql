-- The last of the duplicated masters. Users and roles are platform-service's.
--
-- app_role held a row literally named "Quote Approver", and app_user held people with passwords.
-- Both are gone: who may approve a quote is now a platform role named in configuration
-- (quotes.approver-role, default MANAGER), and who someone is comes from the token.
--
-- Nothing in quote_header references these tables — created_by and updated_by hold user ids, and
-- those ids are platform user ids now, which is what the notification lookups use.

DROP TABLE IF EXISTS app_user CASCADE;
DROP TABLE IF EXISTS app_role CASCADE;

-- Database role for the application (blocker 10). Run once as an administrator before the first deployment.
-- The role owns the schema (Flyway and the start-up checks alter tables) but is not a superuser and has no BYPASSRLS:
-- PostgreSQL never applies row-level security to superusers, so connecting as "postgres" would switch the tenant
-- isolation off.
create role mf_app login password :'app_password' nosuperuser nobypassrls nocreaterole nocreatedb;
create database microfinance owner mf_app;
\connect microfinance
alter schema public owner to mf_app;

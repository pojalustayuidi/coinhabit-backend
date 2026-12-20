\set ON_ERROR_STOP on

\connect coinhabit_auth
\getenv pass AUTH_DB_PASSWORD
SELECT 'CREATE ROLE ch_auth LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ch_auth')\gexec
ALTER ROLE ch_auth LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'pass';
\unset pass
REVOKE CONNECT ON DATABASE coinhabit_auth FROM PUBLIC;
GRANT CONNECT ON DATABASE coinhabit_auth TO ch_auth;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ch_auth;
-- Existing Compose tables and Flyway history were owned by postgres.
SELECT format('ALTER TABLE public.%I OWNER TO ch_auth', tablename)
FROM pg_tables WHERE schemaname='public' AND tableowner='postgres'\gexec

\connect habit_db
\getenv pass HABIT_DB_PASSWORD
SELECT 'CREATE ROLE ch_habit LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ch_habit')\gexec
ALTER ROLE ch_habit LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'pass';
\unset pass
REVOKE CONNECT ON DATABASE habit_db FROM PUBLIC;
GRANT CONNECT ON DATABASE habit_db TO ch_habit;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ch_habit;
-- Existing Compose tables and Flyway history were owned by postgres.
SELECT format('ALTER TABLE public.%I OWNER TO ch_habit', tablename)
FROM pg_tables WHERE schemaname='public' AND tableowner='postgres'\gexec

\connect savings_db
\getenv pass SAVINGS_DB_PASSWORD
SELECT 'CREATE ROLE ch_savings LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ch_savings')\gexec
ALTER ROLE ch_savings LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'pass';
\unset pass
REVOKE CONNECT ON DATABASE savings_db FROM PUBLIC;
GRANT CONNECT ON DATABASE savings_db TO ch_savings;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ch_savings;
-- Existing Compose tables and Flyway history were owned by postgres.
SELECT format('ALTER TABLE public.%I OWNER TO ch_savings', tablename)
FROM pg_tables WHERE schemaname='public' AND tableowner='postgres'\gexec

\connect gamification_db
\getenv pass GAMIFICATION_DB_PASSWORD
SELECT 'CREATE ROLE ch_gamification LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='ch_gamification')\gexec
ALTER ROLE ch_gamification LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'pass';
\unset pass
REVOKE CONNECT ON DATABASE gamification_db FROM PUBLIC;
GRANT CONNECT ON DATABASE gamification_db TO ch_gamification;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ch_gamification;
-- Existing Compose tables and Flyway history were owned by postgres.
SELECT format('ALTER TABLE public.%I OWNER TO ch_gamification', tablename)
FROM pg_tables WHERE schemaname='public' AND tableowner='postgres'\gexec

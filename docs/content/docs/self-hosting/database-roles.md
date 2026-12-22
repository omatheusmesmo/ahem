---
title: Database roles
description: Give the running server a PostgreSQL role that cannot change the schema or rewrite the audit log.
---

With one role, the server owns its tables. A flaw that lets someone run SQL through it, such as an injection bug, then lets them drop tables, create functions and rewrite the audit log. With two roles, the owner runs the migrations at startup and the server connects as a role that can only read and write rows.

Two roles are optional. Without them, Ahem behaves as before.

## What each role can do

| | Owner (`POSTGRES_USER`) | Runtime role (for example `ahem_app`) |
| --- | --- | --- |
| Used by | Flyway, at startup | The running server |
| Create, alter or drop objects | Yes | No, temporary tables included |
| `SELECT`, `INSERT`, `UPDATE`, `DELETE` on tables | Yes | Yes |
| `audit_event` | Everything | `SELECT` and `INSERT` only |
| Old audit events | Everything | Only through `purge_audit_events`, never younger than 29 days, at most 5000 per call |
| `flyway_schema_history` | Everything | Nothing |
| Tables added by later releases | Owns them | Same rights, through default privileges |

The rights on `audit_event`, `purge_audit_events` and `flyway_schema_history` are applied again at every start, by the server's `afterMigrate` migration step.

## What two roles do not protect against

The server migrates its own database, so its process holds the owner password too. Two roles stop SQL that goes through the server's connection pool. They do not stop someone who can run code in the server's process or read its environment. Keeping the server's [network](/docs/self-hosting/network-isolation/) and container restricted still matters.

## New installation

Set both values in `deploy/.env` before the first start:

```dotenv
AHEM_DB_RUNTIME_USER=ahem_app
AHEM_DB_RUNTIME_PASSWORD=<output of: openssl rand -base64 32>
```

On an empty data directory, PostgreSQL runs `deploy/postgres/10-runtime-role.sh`, which creates the role and its privileges. Compose then points the server at the runtime role and gives Flyway the owner credentials.

## Existing installation

Back up first. The init script does not run again by itself on a database that already exists, so run it once:

```shell
# 1. Set AHEM_DB_RUNTIME_USER and AHEM_DB_RUNTIME_PASSWORD in deploy/.env (and take the new compose.yaml).
docker compose -f deploy/compose.yaml stop ahem
# 2. Recreate PostgreSQL with the new variables and the script mounted. The data volume stays.
docker compose -f deploy/compose.yaml up -d --wait postgres
# 3. Create the runtime role.
docker compose -f deploy/compose.yaml exec postgres bash /docker-entrypoint-initdb.d/10-runtime-role.sh
# 4. Start the server with the two roles.
docker compose -f deploy/compose.yaml up -d
```

The script can be run again, for example after you change `AHEM_DB_RUNTIME_PASSWORD`.

To go back to one role, remove the two variables and run `docker compose -f deploy/compose.yaml up -d`.

## Without Compose

Run this as the role that owns the schema (the one Ahem has used so far), in the Ahem database. Replace `ahem` with the database name, `ahem_app` with the runtime role, and set a password with `\password ahem_app` so that it never appears in a file or in the shell history:

```sql
CREATE ROLE ahem_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

REVOKE TEMPORARY ON DATABASE ahem FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT CONNECT ON DATABASE ahem TO ahem_app;
GRANT USAGE ON SCHEMA public TO ahem_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO ahem_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ahem_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ahem_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ahem_app;

REVOKE UPDATE, DELETE, TRUNCATE ON audit_event FROM ahem_app;
REVOKE ALL ON flyway_schema_history FROM ahem_app;
```

On a new database, leave out the last two statements: the tables do not exist yet and the server applies the same rules when it starts. `ALTER DEFAULT PRIVILEGES` covers the objects of the role that runs it, so it must be the owner. Do not make the runtime role a member of the owner or of `pg_write_all_data`.

Then give the server both sets of credentials:

| Variable | Value |
| --- | --- |
| `QUARKUS_DATASOURCE_USERNAME`, `QUARKUS_DATASOURCE_PASSWORD` | The runtime role |
| `AHEM_DB_MIGRATION_USER`, `AHEM_DB_MIGRATION_PASSWORD` | The owner |

Setting only one of the migration variables stops the server at startup. All four also accept a `_FILE` suffix.

## Secrets from files

To keep the passwords out of `deploy/.env`, mount them and point the `_FILE` variables at the mounted paths, with an override file next to your own:

```yaml
services:
  ahem:
    environment:
      AHEM_DB_MIGRATION_PASSWORD: !reset null
      QUARKUS_DATASOURCE_PASSWORD: !reset null
    secrets: [db_runtime_password, db_owner_password]
  postgres:
    secrets: [db_runtime_password, db_owner_password]

secrets:
  db_runtime_password:
    file: ./secrets/db_runtime_password
  db_owner_password:
    file: ./secrets/db_owner_password
```

```dotenv
AHEM_DB_RUNTIME_USER=ahem_app
AHEM_DB_RUNTIME_PASSWORD_FILE=/run/secrets/db_runtime_password
AHEM_DB_MIGRATION_PASSWORD_FILE=/run/secrets/db_owner_password
POSTGRES_PASSWORD_FILE=/run/secrets/db_owner_password
```

The files must be readable by the user of each container. `POSTGRES_PASSWORD_FILE` must hold the owner password that PostgreSQL was initialised with, and `POSTGRES_PASSWORD` must then be empty or removed from `deploy/.env`: PostgreSQL refuses to start with both. The two `!reset` lines keep the password variables out of the server's environment; the server process can still read the mounted files. To keep every other secret in files too, see [Secrets from files only](/docs/self-hosting/hardened-deployment/#secrets-from-files-only).

## Connection hardening

- **`scram-sha-256`**: PostgreSQL 18 stores passwords with it and the official image requires it for network connections. To check an older data directory, run `SELECT rolname FROM pg_authid WHERE rolpassword LIKE 'md5%';` as a superuser: it must return no rows. Set the password of any role it lists again. Connections over the local socket inside the PostgreSQL container are trusted, so anyone who can `exec` into it is a database superuser.
- **No published port**: `deploy/compose.yaml` publishes no port for PostgreSQL and keeps it on an internal network. Keep it that way. To use `psql`, run `docker compose -f deploy/compose.yaml exec postgres psql`.
- **Outside Compose**: let PostgreSQL listen only where the server runs, allow only the two roles in `pg_hba.conf` with `scram-sha-256`, and use TLS (`sslmode=verify-full` in the JDBC URL) when the connection leaves the host.

## Restoring a dump

A dump does not contain roles. Restore into a database where the runtime role already exists (the Compose script creates it), then start the server, which applies the `audit_event` rules again.

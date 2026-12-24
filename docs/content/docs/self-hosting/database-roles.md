---
title: Database roles
description: Give the running server a PostgreSQL role that cannot change the schema or rewrite the audit log.
---

With one role, the server owns its tables. A flaw that lets someone run SQL through it, such as an injection bug, then lets them drop tables, create functions and rewrite the audit log. With two roles, the owner runs the migrations at startup and the server connects as a role that can only read and write rows.

## TL;DR

1. In `deploy/.env`, set `AHEM_DB_RUNTIME_USER=ahem_app`.
2. Set `AHEM_DB_RUNTIME_PASSWORD` to the output of `openssl rand -base64 32`.
3. On an [existing installation](#existing-installation), first back up and take the new `deploy/compose.yaml` and `deploy/postgres/10-runtime-role.sh`.
4. Run `docker compose -f deploy/compose.yaml up -d`.
5. Without Compose, [create the role with SQL](#without-compose) and give the server both sets of credentials.

`deploy/compose.yaml` sets up both roles. A new installation needs the runtime role; a database from before this keeps starting with one role until you set it.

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

## Row level security between users

Every table with rows of a user has [row level security](https://www.postgresql.org/docs/18/ddl-rowsecurity.html), enabled and forced. In each transaction the server tells PostgreSQL which user it acts for, and PostgreSQL shows and accepts only that user's rows, even if a query of the server forgets to filter by owner. A transaction that names no user sees none. An instance administrator also reaches the user list, sessions, keys, grants, invitations, limits and the audit log of others, never their accounts, publications, media or passkeys. Background jobs run as the user each piece of work belongs to; only maintenance that exists to cross users (claiming due publications, retention and media cleanup, vault rotation, media relocation, storage totals, connection expiry warnings, the YouTube reconfirmation) reaches every user's rows.

It is a guard against mistakes in the server, not against someone who can run their own SQL: the settings are ordinary ones that any session can change.

Whether it applies depends on the role the server connects with. PostgreSQL never applies it to superusers or roles with `BYPASSRLS`:

| Installation | Row level security |
| --- | --- |
| Two roles | In effect. |
| One role, Compose (only an installation from before the two roles) | **Not in effect**: `POSTGRES_USER` is a superuser. The `database-role` service and the server log a warning. Set the two roles below to turn it on. |
| One role that owns the tables and is not a superuser | In effect, also for the owner. |

Nothing has to be done on upgrade: no data moves and migrations still see every row.

**Backups with an owner that is not a superuser** (for example a managed database): `pg_dump` stops with `query would be affected by row-level security policy`. Dump as a superuser or a role with `BYPASSRLS`, or keep the owner and declare that the dump crosses users:

```shell
PGOPTIONS="-c ahem.across_owners=on" pg_dump --enable-row-security --format=custom --file=ahem.dump ahem
```

The same setting is needed to read rows in `psql` as such a role: `SET ahem.across_owners = 'on';`. The Compose backup commands run as `POSTGRES_USER`, a superuser, and need no change.

## How Compose creates the runtime role

Before every start of the server, the `database-role` service runs `deploy/postgres/10-runtime-role.sh`, waits for it to finish and only then lets `ahem` start. The script connects as `POSTGRES_USER`, creates the role when it is missing, sets its password and its rights in one transaction, and exits. PostgreSQL also runs it once on an empty data directory. The statement that carries the password is kept out of the PostgreSQL log.

## New installation

Set both values in `deploy/.env` before the first start (`deploy/.env.example` already has the name):

```dotenv
AHEM_DB_RUNTIME_USER=ahem_app
AHEM_DB_RUNTIME_PASSWORD=<output of: openssl rand -base64 32>
```

Without them, `database-role` stops with a message that names the two variables and the server does not start.

## Existing installation

An installation with one role keeps starting after the upgrade, with a warning. To switch, back up, take the new `deploy/compose.yaml` and `deploy/postgres/10-runtime-role.sh`, add the two values above to `deploy/.env` and run:

```shell
docker compose -f deploy/compose.yaml up -d
```

No data moves. To change the runtime password, change `AHEM_DB_RUNTIME_PASSWORD` and run the same command.

To go back to one role, remove the two variables and run it again.

If you keep your own secrets override file, add the `database-role` entry shown in [Secrets from files](#secrets-from-files). Until you do, the service cannot read the files: it logs a warning, changes nothing and lets the server start as before.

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
  database-role:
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

A dump does not contain roles. Restore into a database where the runtime role already exists (the Compose stack creates it), then start the server, which applies the `audit_event` rules again.

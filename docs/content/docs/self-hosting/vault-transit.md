---
title: Vault Transit
description: Optional external key management with HashiCorp Vault or OpenBao Transit.
---

By default, Ahem encrypts OAuth tokens and admin TOTP secrets in PostgreSQL with AES-256-GCM using keys from configuration (`ahem.vault.provider=config`, loaded via `AHEM_VAULT_KEYS_<version>` or `AHEM_VAULT_KEYS_<version>_FILE` Docker secrets).

## TL;DR

1. Check that you [need it](#when-to-use-vault-transit-and-when-not-to): for your own accounts on a small board, you do not.
2. Build with `./mvnw -B verify -Dahem.vault.transit.enabled=true`.
3. Enable Transit: `bao secrets enable transit`, then `bao write -f transit/keys/ahem type=aes256-gcm96`.
4. Set `AHEM_VAULT_PROVIDER=vault-transit`, `AHEM_VAULT_TRANSIT_URL` and the AppRole id and secret.
5. Restart Ahem and check that readiness passes.
6. To move existing rows, call [the migration endpoint](#migrating-between-config-and-vault-transit).

For deployments that require external key custody, Ahem offers an optional `vault-transit` key provider backed by the HashiCorp Vault or OpenBao Transit secrets engine. Key material never leaves Vault or OpenBao: Ahem sends plaintext and per-row associated data over HTTP and stores only the returned `vault:v<N>:...` ciphertext.

## When to use Vault Transit (and when not to)

**Skip Vault Transit if:**

- You run Ahem for your own accounts on a single-board computer or small VPS (such as the 8 GB ARM64 Orange Pi 5 reference host). Running OpenBao or Vault alongside Ahem and PostgreSQL adds memory overhead, seal/unseal operations, and another backup surface for little practical gain over `AHEM_VAULT_KEYS_1_FILE` Docker secrets.
- You do not already operate a Vault or OpenBao cluster.

**Use Vault Transit if:**

- You already run HashiCorp Vault or OpenBao in your infrastructure.
- You need centralized key custody, hardware-backed auto-unseal, or audit logs of every decrypt operation.
- Compliance or multi-operator policies prohibit storing raw encryption keys on the application host.

## Build with the provider

The provider is part of `ahem-server` but is left out of a default build. Switch it on at build time with the `ahem.vault.transit.enabled` property:

```shell
./mvnw -B verify -Dahem.vault.transit.enabled=true
```

For a native executable:

```shell
./mvnw -B verify -Dnative -Dahem.vault.transit.enabled=true
```

The property is read when the application is built. Setting it on a running server has no effect. If you set `ahem.vault.provider=vault-transit` on a binary built without it, startup fails fast with a message instructing you to rebuild.

## Configure Vault or OpenBao

Enable the Transit secrets engine, create an `aes256-gcm96` key, and grant Ahem a minimal policy:

```shell
bao secrets enable transit
bao write -f transit/keys/ahem type=aes256-gcm96
```

Example policy (`ahem-transit.hcl`):

```hcl
path "transit/encrypt/ahem" {
  capabilities = ["update"]
}
path "transit/decrypt/ahem" {
  capabilities = ["update"]
}
path "transit/keys/ahem" {
  capabilities = ["read"]
}
path "transit/keys/ahem/rotate" {
  capabilities = ["update"]
}
```

## Server configuration

Set `AHEM_VAULT_PROVIDER=vault-transit` and configure either AppRole (recommended for production) or a static token:

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `AHEM_VAULT_PROVIDER` | `config` | Active key provider (`config` or `vault-transit`) |
| `AHEM_VAULT_TRANSIT_URL` | | Base URL of Vault or OpenBao (for example `http://openbao:8200`) |
| `AHEM_VAULT_TRANSIT_MOUNT` | `transit` | Mount path of the Transit secrets engine |
| `AHEM_VAULT_TRANSIT_KEY_NAME` | `ahem` | Name of the Transit key |
| `AHEM_VAULT_TRANSIT_NAMESPACE` | | Optional Vault Enterprise or OpenBao namespace |
| `AHEM_VAULT_TRANSIT_AUTH_MOUNT` | `approle` | AppRole auth mount path |
| `AHEM_VAULT_TRANSIT_ROLE_ID` | | AppRole role id (supports `_FILE`) |
| `AHEM_VAULT_TRANSIT_SECRET_ID` | | AppRole secret id (supports `_FILE`) |
| `AHEM_VAULT_TRANSIT_TOKEN` | | Static token fallback when AppRole is not used (supports `_FILE`) |
| `AHEM_VAULT_TRANSIT_DERIVED` | `false` | Set `true` only if the Transit key was created with `derived=true` |

## Failure behaviour

If Vault or OpenBao is unreachable, sealed, or rejects authentication:

- Readiness (`/q/health/ready` on the management interface) reports `Vault key` as `DOWN` with a clear reason.
- Outbound publishing steps treat the outage as `Retryable` without tripping the social network circuit breakers.
- Ahem never falls back to storing unencrypted tokens.

## Migrating between `config` and `vault-transit`

Each encrypted row records the provider that sealed it (`credential.provider` and `app_user.totp_provider`). You can migrate existing credentials and TOTP secrets to `vault-transit` without reconnecting accounts:

1. Build and deploy Ahem with `-Dahem.vault.transit.enabled=true`.
2. Set `AHEM_VAULT_PROVIDER=vault-transit` and the `AHEM_VAULT_TRANSIT_*` variables, while keeping your existing `AHEM_VAULT_KEYS_*` variables configured so Ahem can still decrypt existing `config` rows.
3. Restart Ahem and verify readiness passes: `docker compose -f deploy/compose.yaml exec ahem /work/healthcheck && echo ready`.
4. Call the admin migration endpoint (include `X-Ahem-Totp` when TOTP is enrolled):

```shell
curl -X POST \
  -H "Authorization: Bearer $AHEM_ADMIN_KEY" \
  -H "X-Ahem-Totp: 123456" \
  "http://localhost:8080/api/v1/admin/vault/migrate?sourceProvider=config"
```

Each row commits independently. If Vault becomes unreachable mid-way, already-migrated rows stay safely encrypted under `vault-transit` and re-running the endpoint resumes from the remaining rows. Once `remaining` is `0`, you can remove `AHEM_VAULT_KEYS_*` from your environment and restart.

To migrate back from `vault-transit` to `config`, reverse the steps: set `AHEM_VAULT_PROVIDER=config` with both `AHEM_VAULT_KEYS_1` and `AHEM_VAULT_TRANSIT_*` present, call `POST /api/v1/admin/vault/migrate?sourceProvider=vault-transit`, and then remove the Vault Transit settings.

## Docker Compose example with OpenBao

Add an OpenBao service alongside `deploy/compose.yaml` (using an overlay file such as `deploy/compose.openbao.yaml`). A service without a `networks` entry joins the `default` network, where `ahem` reaches it and PostgreSQL does not. For a Vault or OpenBao server elsewhere on your LAN, add an exception to the [firewall rules](/docs/self-hosting/network-isolation/#block-the-home-network):

```yaml
services:
  openbao:
    image: quay.io/openbao/openbao:2.1
    restart: unless-stopped
    cap_add:
      - IPC_LOCK
    environment:
      BAO_ADDR: http://127.0.0.1:8200
    volumes:
      - openbao-data:/openbao/file
      - ./openbao.hcl:/openbao/config/openbao.hcl:ro
    command: ["server", "-config=/openbao/config/openbao.hcl"]
    mem_limit: 256m

  ahem:
    depends_on:
      - openbao
    environment:
      AHEM_VAULT_PROVIDER: vault-transit
      AHEM_VAULT_TRANSIT_URL: http://openbao:8200
      AHEM_VAULT_TRANSIT_MOUNT: transit
      AHEM_VAULT_TRANSIT_KEY_NAME: ahem
      AHEM_VAULT_TRANSIT_ROLE_ID: ${AHEM_VAULT_TRANSIT_ROLE_ID}
      AHEM_VAULT_TRANSIT_SECRET_ID: ${AHEM_VAULT_TRANSIT_SECRET_ID}

volumes:
  openbao-data:
```

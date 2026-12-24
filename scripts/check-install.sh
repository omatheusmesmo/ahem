#!/usr/bin/env bash
# Proves that deploy/install.sh, run from this checkout, leaves a directory that Compose accepts: every file
# the Compose files mount is there, .env has mode 600 and every required value, no secret is printed, a
# second run keeps .env and a run without a way to get the admin password writes none. The ahem CLI is
# replaced by a stub that only answers hash-password. Nothing is downloaded or started.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

mkdir "$work/bin"
cat >"$work/bin/ahem" <<'STUB'
#!/usr/bin/env bash
[[ $* == *--help* ]] && exit 0
IFS= read -r password || exit 2
[[ ${#password} -ge 20 ]] || exit 2
printf '%s\n' '$argon2id$v=19$m=19456,t=2,p=1$c3R1YnNhbHQ$c3R1Ymhhc2g'
STUB
chmod +x "$work/bin/ahem"
(umask 077 && openssl rand -base64 32 >"$work/password")

home="$work/home"
project="ahem-install-check-$$"

fail() {
    printf 'FAILED: %s\n' "$1" >&2
    exit 1
}

install_ahem() {
    (umask 077 && PATH="$work/bin:$PATH" AHEM_HOME="$1" AHEM_SOURCE_DIR="$repo_root/deploy" \
        COMPOSE_PROJECT_NAME="$project" AHEM_ADMIN_PASSWORD_FILE="$2" \
        setsid -w bash <"$repo_root/deploy/install.sh")
}

value_of() {
    sed -n "s/^$1=//p" "$home/.env"
}

install_ahem "$home" "$work/password" >"$work/first.log" 2>&1 || {
    cat "$work/first.log" >&2
    fail 'the first run failed'
}

mode="$(stat -c %a "$home/.env")"
[[ $mode == 600 ]] || fail ".env has mode $mode"

secrets=(POSTGRES_PASSWORD AHEM_DB_RUNTIME_PASSWORD AHEM_BOOTSTRAP_API_KEY AHEM_ADMIN_PASSWORD_HASH
    AHEM_SESSION_ENCRYPTION_KEY AHEM_VAULT_KEYS_1 AHEM_PUBLIC_MEDIA_SIGNING_KEY)
for key in "${secrets[@]}" AHEM_DB_RUNTIME_USER AHEM_ADMIN_USERNAME AHEM_PUBLIC_BASE_URL; do
    value="$(value_of "$key")"
    [[ -n $value && $value != "''" ]] || fail "$key is empty"
done
for key in "${secrets[@]}"; do
    if grep -qF -- "$(value_of "$key")" "$work/first.log"; then
        fail "the installer printed $key"
    fi
done
if grep -qFf "$work/password" "$work/first.log" "$home/.env"; then
    fail 'the admin password was printed or stored'
fi
distinct="$(for key in "${secrets[@]}"; do value_of "$key"; done | sort -u | wc -l)"
((distinct == ${#secrets[@]})) || fail 'two secrets have the same value'

unreadable="$(find "$home/postgres" "$home/cloudflared" ! -perm -o+r)"
[[ -z $unreadable ]] || fail "containers cannot read: $unreadable"

compose() {
    env -i PATH="$PATH" HOME="$HOME" docker compose --env-file "$home/.env" -f "$home/compose.yaml" "$@"
}

compose config -q || fail 'Compose refuses the installed files'
rendered="$(compose -f "$home/compose.cloudflared.yaml" -f "$home/compose.mcp-port.yaml" --profile mcp config --format json)" ||
    fail 'Compose refuses the installed overlays'
sources="$(jq -r '.services[].volumes[]? | select(.type == "bind") | .source' <<<"$rendered" | sort -u)"
[[ -n $sources ]] || fail 'no mounted file or directory found'
while read -r source; do
    [[ -e $source ]] || fail "$source is mounted and the installer did not create it"
done <<<"$sources"
[[ -e $home/cloudflared/config.example.yml ]] || fail 'the tunnel example is missing'

cp "$home/.env" "$work/env.before"
install_ahem "$home" '' >"$work/second.log" 2>&1 || {
    cat "$work/second.log" >&2
    fail 'the second run failed'
}
cmp -s "$work/env.before" "$home/.env" || fail 'the second run changed .env'
grep -q 'Kept the existing' "$work/second.log" || fail 'the second run does not say that it kept .env'

if install_ahem "$work/unattended" '' >"$work/third.log" 2>&1; then
    fail 'a run without a terminal and without a password file succeeded'
fi
grep -q AHEM_ADMIN_PASSWORD_FILE "$work/third.log" || fail 'the refusal does not name AHEM_ADMIN_PASSWORD_FILE'
[[ ! -e $work/unattended ]] || fail 'the refused run left files behind'

echo 'ok: deploy/install.sh installs a stack that Compose accepts and keeps an existing .env'

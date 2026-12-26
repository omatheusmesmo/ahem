#!/usr/bin/env bash
# Installs or updates the Docker Compose deployment of the Ahem server in one directory.
#
#   curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash
#   curl -fsSL https://raw.githubusercontent.com/omatheusmesmo/ahem/main/deploy/install.sh | bash -s -- --start
#
# Environment:
#   AHEM_HOME                 directory to install into (default $HOME/ahem)
#   AHEM_REF                  branch or tag the files are downloaded from (default main)
#   AHEM_REPO                 GitHub repository (default omatheusmesmo/ahem)
#   AHEM_SOURCE_DIR           copy the files from this deploy/ directory instead of downloading them
#   AHEM_ADMIN_PASSWORD_FILE  file whose first line is the admin password, for a run without a terminal
#
# A new .env gets freshly generated secrets. An existing .env is never changed, so running the script again
# updates the Compose files only.
set -euo pipefail

repo="${AHEM_REPO:-omatheusmesmo/ahem}"
ref="${AHEM_REF:-main}"
home_dir="${AHEM_HOME:-${HOME}/ahem}"
source_dir="${AHEM_SOURCE_DIR:-}"
password_file="${AHEM_ADMIN_PASSWORD_FILE:-}"
admin_user=admin
admin_hash=''
work=''

files=(
    compose.yaml
    .env.example
    postgres/10-runtime-role.sh
    compose.cloudflared.yaml
    compose.mcp-port.yaml
    cloudflared/config.example.yml
)

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

need() {
    command -v "$1" >/dev/null 2>&1 || fail "$1 is required and was not found on PATH. $2"
}

cleanup() {
    [[ -z $work ]] || rm -rf "$work"
}

check_prerequisites() {
    [[ $(uname -s) == Linux ]] || fail "Unsupported OS: $(uname -s). Currently supported: Linux."
    need docker 'Install Docker Engine first.'
    docker compose version >/dev/null 2>&1 || fail 'Docker Compose v2 is required: "docker compose version" does not work.'
    need openssl 'It generates the secrets.'
    [[ -n $source_dir ]] || need curl 'It downloads the files.'
}

fetch() {
    local path=$1 destination=$2
    mkdir -p "$(dirname "$destination")"
    if [[ -n $source_dir ]]; then
        cp "${source_dir}/${path}" "$destination" || fail "Cannot copy ${path} from ${source_dir}."
    else
        curl -fsSL "https://raw.githubusercontent.com/${repo}/${ref}/deploy/${path}" -o "$destination" ||
            fail "Cannot download deploy/${path} of ${repo} at ${ref}."
    fi
}

install_files() {
    local path
    for path in "${files[@]}"; do
        fetch "$path" "${work}/files/${path}"
    done
    mkdir -p "$home_dir" "${home_dir}/postgres" "${home_dir}/cloudflared"
    chmod 755 "${home_dir}/postgres" "${home_dir}/cloudflared"
    for path in "${files[@]}"; do
        install -m 0644 "${work}/files/${path}" "${home_dir}/${path}"
    done
}

refuse_orphaned_database() {
    local project="${COMPOSE_PROJECT_NAME:-ahem}" volumes
    volumes=$(docker volume ls --quiet) || fail 'Cannot reach the Docker daemon. Is it running, and may this user use it?'
    if grep -qx "${project}_ahem-postgres" <<<"$volumes"; then
        fail "The Docker volume ${project}_ahem-postgres holds the database of an earlier installation, and ${home_dir} has no .env." \
            "New secrets would not open it. Copy the .env of that installation to ${home_dir}/.env and run this again," \
            "or set AHEM_HOME to the directory that holds it."
    fi
}

find_cli() {
    if command -v ahem >/dev/null 2>&1 && ahem admin hash-password --help >/dev/null 2>&1; then
        cli=$(command -v ahem)
        return
    fi
    need python3 'It is needed to download the ahem CLI. You can install the CLI yourself instead.'
    local version=latest
    [[ $ref != v[0-9]* ]] || version=$ref
    echo 'Downloading the ahem CLI into a temporary directory to hash the admin password...'
    fetch install-cli.sh "${work}/install-cli.sh"
    AHEM_REPO="$repo" INSTALL_DIR="${work}/bin" bash "${work}/install-cli.sh" "$version" >/dev/null </dev/null ||
        fail 'Cannot install the ahem CLI.'
    cli="${work}/bin/ahem"
}

hash_of() {
    local password=$1
    admin_hash=$(printf '%s\n' "$password" | "$cli" admin hash-password --stdin --username "$admin_user") || return 1
    [[ $admin_hash == '$argon2id$'* && $admin_hash != *[$'\n'\']* ]] ||
        fail 'The ahem CLI did not print an Argon2id hash.'
}

hash_admin_password() {
    local password='' repeat='' attempt
    if [[ -n $password_file ]]; then
        [[ -r $password_file ]] || fail "Cannot read AHEM_ADMIN_PASSWORD_FILE: ${password_file}"
        find_cli
        IFS= read -r password <"$password_file" || [[ -n $password ]] || fail "${password_file} is empty."
        hash_of "${password%$'\r'}" || fail 'The admin password was rejected.'
        return
    fi
    { : </dev/tty; } 2>/dev/null ||
        fail 'There is no terminal to ask for the admin password: set AHEM_ADMIN_PASSWORD_FILE to a file that holds it.'
    find_cli
    printf 'Choose the password of the web UI user "%s" (20 to 128 characters).\n' "$admin_user"
    for attempt in 1 2 3; do
        IFS= read -rsp 'New admin password: ' password </dev/tty
        printf '\n' >/dev/tty
        IFS= read -rsp 'Repeat the password: ' repeat </dev/tty
        printf '\n' >/dev/tty
        if [[ $password != "$repeat" ]]; then
            echo 'The two passwords do not match.' >&2
        elif hash_of "$password"; then
            return
        fi
    done
    fail "No admin password was accepted after ${attempt} attempts."
}

random_key() {
    openssl rand -base64 32
}

write_env() {
    local postgres_password runtime_password session_key vault_key media_key api_key line key filled=0
    postgres_password=$(random_key)
    runtime_password=$(random_key)
    session_key=$(random_key)
    vault_key=$(random_key)
    media_key=$(random_key)
    api_key=$(random_key | tr '+/' '-_' | tr -d '=')

    local -A values=(
        [POSTGRES_PASSWORD]=$postgres_password
        [AHEM_DB_RUNTIME_USER]=ahem_app
        [AHEM_DB_RUNTIME_PASSWORD]=$runtime_password
        [AHEM_BOOTSTRAP_API_KEY]="ahm_${api_key}"
        [AHEM_ADMIN_USERNAME]=$admin_user
        [AHEM_ADMIN_PASSWORD_HASH]="'${admin_hash}'"
        [AHEM_SESSION_ENCRYPTION_KEY]=$session_key
        [AHEM_VAULT_KEYS_1]=$vault_key
        [AHEM_PUBLIC_MEDIA_SIGNING_KEY]=$media_key
    )

    local temporary
    temporary=$(umask 077 && mktemp "${home_dir}/.env.XXXXXX")
    while IFS= read -r line || [[ -n $line ]]; do
        key=${line%%=*}
        if [[ $line == *=* && $key =~ ^[A-Z0-9_]+$ && -n ${values[$key]+set} ]]; then
            printf '%s=%s\n' "$key" "${values[$key]}"
            filled=$((filled + 1))
        else
            printf '%s\n' "$line"
        fi
    done <"${home_dir}/.env.example" >"$temporary"
    if ((filled != ${#values[@]})); then
        rm -f "$temporary"
        fail ".env.example does not name every value this script fills. Use the install.sh of the same ref as the files."
    fi
    chmod 600 "$temporary"
    mv -n "$temporary" "${home_dir}/.env"
    rm -f "$temporary"
}

next_steps() {
    local started=$1
    printf '\nAhem is installed in %s\n\n' "$home_dir"
    if [[ $started == false ]]; then
        printf 'Start it:\n  cd %q\n  docker compose up -d\n\n' "$home_dir"
    fi
    printf 'Sign in at http://localhost:8080/ui/ (on this machine) with the user in AHEM_ADMIN_USERNAME.\n'
    printf 'The secrets are in %s/.env. Keep a copy of that file somewhere else.\n' "$home_dir"
    printf 'AHEM_BOOTSTRAP_API_KEY in it is an admin API key: create your own keys, revoke it and remove it.\n'
    printf 'Docs: https://github.com/%s/blob/%s/docs/content/docs/self-hosting/index.md\n' "$repo" "$ref"
}

main() {
    local start=false argument
    for argument in "$@"; do
        case $argument in
            --start) start=true ;;
            *) fail "Unknown argument: ${argument}. The only argument is --start." ;;
        esac
    done

    check_prerequisites
    work=$(mktemp -d)
    trap cleanup EXIT

    local keep_env=false
    if [[ -e ${home_dir}/.env ]]; then
        keep_env=true
    else
        refuse_orphaned_database
        hash_admin_password
    fi

    install_files
    home_dir=$(cd "$home_dir" && pwd)

    if [[ $keep_env == true ]]; then
        echo "Kept the existing ${home_dir}/.env: only the Compose files were updated."
        echo "Compare it with ${home_dir}/.env.example for new settings."
    else
        write_env
        echo "Created ${home_dir}/.env with new secrets."
    fi

    if [[ $start == true ]]; then
        docker compose --project-directory "$home_dir" -f "${home_dir}/compose.yaml" up -d </dev/null
    fi
    next_steps "$start"
}

main "$@"

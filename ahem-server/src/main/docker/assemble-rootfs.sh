#!/usr/bin/env bash
# Assembles the root filesystem of a shell-less runtime image inside the UBI 10 builder stage, so that
# every library matches the glibc the native executable was linked against. ahem-server, ahem-mcp and
# the root Dockerfile use it (ahem-mcp keeps an identical copy, because its build context is separate).
#
#   assemble-rootfs.sh <rootfs> <application directory> [--awt]
#
# It copies the libraries that ldd reports for the executables, the ones that are only loaded with
# dlopen (NSS, libgcc_s, FreeType, fontconfig), the CA bundle, the accounts and, with --awt, the fonts.
# The RPM database is reduced to the packages that own a copied file, so that vulnerability scanners
# and SBOM tools still see what the image contains.
set -euo pipefail

root=$1
app=$2
awt=${3:-}

copied=$(mktemp)

copy_file() {
    mkdir -p "$root$(dirname "$1")"
    cp -L --preserve=mode "$1" "$root$1"
    readlink -f "$1" >> "$copied"
}

copy_tree() {
    mkdir -p "$root$(dirname "$1")"
    cp -a "$1" "$root$1"
    find "$1" >> "$copied"
}

mkdir -p "$root/usr/lib" "$root/usr/lib64"
ln -s usr/lib "$root/lib"
ln -s usr/lib64 "$root/lib64"

libraries=(libc.so.6 libm.so.6 libdl.so.2 libpthread.so.0 librt.so.1 libresolv.so.2 libz.so.1
    libgcc_s.so.1 libnss_files.so.2 libnss_dns.so.2)
if [[ "$awt" = "--awt" ]]; then
    libraries+=(libfreetype.so.6 libfontconfig.so.1)
fi

targets=()
for library in "${libraries[@]}"; do
    copy_file "/lib64/$library"
    targets+=("/lib64/$library")
done
for file in "$app"/*; do
    # The X11 toolkit needs libraries that a headless server never loads and no image of Ahem has had.
    if [[ "$(basename "$file")" != "libawt_xawt.so" ]]; then
        targets+=("$file")
    fi
done

for target in "${targets[@]}"; do
    if ! dependencies=$(LD_LIBRARY_PATH="$app" ldd "$target" 2>&1); then
        case "$dependencies" in
            *"not a dynamic executable"*) continue ;;
            *) echo "ldd failed for $target: $dependencies" >&2; exit 1 ;;
        esac
    fi
    if grep -q 'not found' <<<"$dependencies"; then
        echo "Missing libraries for $target:" >&2
        grep 'not found' <<<"$dependencies" >&2
        exit 1
    fi
    while read -r path; do
        case "$path" in
            "$app"/*) ;;
            *) copy_file "$path" ;;
        esac
    done < <(awk '$3 ~ /^\// { print $3 } $1 ~ /^\// { print $1 }' <<<"$dependencies")
done

if [[ "$awt" = "--awt" ]]; then
    for directory in /etc/fonts /usr/share/fonts /usr/share/fontconfig /usr/lib/fontconfig; do
        copy_tree "$directory"
    done
fi

ca_bundle=/etc/pki/ca-trust/extracted/pem/tls-ca-bundle.pem
copy_file "$ca_bundle"
mkdir -p "$root/etc/pki/tls/certs"
ln -s "$ca_bundle" "$root/etc/pki/tls/cert.pem"
ln -s "$ca_bundle" "$root/etc/pki/tls/certs/ca-bundle.crt"

copy_file /etc/os-release
copy_file /etc/redhat-release
# The repositories the packages come from: without them a scanner cannot match Red Hat advisories.
copy_file /usr/share/buildinfo/content-sets.json

# The process runs as uid 1001 with the root group, which owns the data directory, as before.
printf '%s\n' 'root:x:0:0:root:/root:/sbin/nologin' 'ahem:x:1001:0:Ahem:/tmp:/sbin/nologin' \
    'nobody:x:65534:65534:nobody:/:/sbin/nologin' > "$root/etc/passwd"
printf '%s\n' 'root:x:0:' 'ahem:x:1001:' 'nobody:x:65534:' > "$root/etc/group"
printf '%s\n' 'passwd: files' 'group: files' 'hosts: files dns' > "$root/etc/nsswitch.conf"

install -d -m 1777 "$root/tmp"
install -d -m 0755 "$root/work"

database=$(rpm --eval '%{_dbpath}')
mkdir -p "$root$database"
cp -a "$database/." "$root$database/"
# rpm -qf fails for files that no package owns (caches, for example): they are expected and skipped.
kept=$(sort -u "$copied" | { xargs -d '\n' rpm -qf --qf '%{NVRA}\n' || true; } | grep -v ' ' | sort -u)
if ! grep -q '^glibc-' <<<"$kept"; then
    echo "The package list does not include glibc, so the RPM database cannot be trusted" >&2
    exit 1
fi
mapfile -t removed < <(comm -23 <(rpm -qa --qf '%{NVRA}\n' | grep -v '^gpg-pubkey' | sort -u) <(printf '%s\n' "$kept"))
rpm --root "$root" --dbpath "$database" -e --justdb --nodeps --noscripts --notriggers "${removed[@]}"
rpm --root "$root" --dbpath "$database" --rebuilddb
rm -f "$copied"
printf 'Packages of the runtime image:\n%s\n' "$kept"

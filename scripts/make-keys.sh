#!/usr/bin/env bash
# Make the image's signing keys in $KEYS_DIR, once for the project. build.sh signs with them.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

# The names Android's build asks for. releasekey is the default one, for apps that name no key.
names=(releasekey testkey platform shared media networkstack nfc bluetooth sdk_sandbox)

umask 077
mkdir -p "$KEYS_DIR"
chmod 700 "$KEYS_DIR"
for name in "${names[@]}"; do
    if [ -e "$KEYS_DIR/$name.pk8" ] || [ -e "$KEYS_DIR/$name.x509.pem" ]; then
        echo "$KEYS_DIR already has $name: not touching any key" >&2
        exit 1
    fi
done

tmp="$(mktemp -d "$KEYS_DIR/.new.XXXXXX")"  # in $KEYS_DIR: private keys never go through /tmp
trap 'rm -rf "$tmp"' EXIT
for name in "${names[@]}"; do
    openssl genrsa -out "$tmp/key.pem" 4096 2>/dev/null
    openssl req -new -x509 -sha256 -key "$tmp/key.pem" -out "$tmp/$name.x509.pem" \
        -days 10950 -subj "/O=Recess/CN=Recess Android $name"
    openssl pkcs8 -in "$tmp/key.pem" -topk8 -outform DER -out "$tmp/$name.pk8" -nocrypt
    rm "$tmp/key.pem"
done
mv "$tmp"/* "$KEYS_DIR/"
echo "keys in $KEYS_DIR: back this folder up now"
openssl x509 -in "$KEYS_DIR/platform.x509.pem" -noout -fingerprint -sha256

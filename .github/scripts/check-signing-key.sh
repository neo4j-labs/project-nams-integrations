#!/usr/bin/env bash
# Signs a scratch file with GPG_PRIVATE_KEY and GPG_PASSPHRASE, and verifies the
# signature with GPG_PUBLIC_KEY alone.
set -euo pipefail

fail() {
  echo "::error::$1"
  exit 1
}

work=$(mktemp -d)
clean_up() {
  gpgconf --homedir "$work/signer" --kill all || true
  gpgconf --homedir "$work/verifier" --kill all || true
  rm -rf "$work"
}
trap clean_up EXIT
mkdir -m 700 "$work/signer" "$work/verifier"

# JReleaser reads an armored key, or the bytes of a key in base64.
import_key() { # home, name of the variable
  local key=${!2:-} file="$work/$2"
  [ -n "$key" ] || fail "$2 is not set."
  if [[ $key == *'-----BEGIN PGP'* ]]; then
    printf '%s\n' "$key" > "$file"
  elif ! base64 --decode <<< "$key" > "$file" 2>/dev/null || grep -q -e '-----BEGIN PGP' "$file"; then
    fail "$2 is not a GPG key that JReleaser reads: export it with --armor, and do not encode it."
  fi
  gpg --homedir "$work/$1" --batch --quiet --import "$file" 2>/dev/null || fail "$2 is not a GPG key."
}

import_key signer GPG_PRIVATE_KEY
import_key verifier GPG_PUBLIC_KEY

echo 'scratch' > "$work/file"
gpg --homedir "$work/signer" --batch --quiet --pinentry-mode loopback --passphrase-fd 3 \
  --output "$work/file.sig" --detach-sign "$work/file" 3<<< "${GPG_PASSPHRASE:-}" \
  || fail 'GPG_PRIVATE_KEY does not sign with GPG_PASSPHRASE.'
gpg --homedir "$work/verifier" --batch --quiet --trust-model always --verify "$work/file.sig" "$work/file" 2>/dev/null \
  || fail 'GPG_PUBLIC_KEY does not verify a signature of GPG_PRIVATE_KEY.'
echo 'GPG_PRIVATE_KEY signs with GPG_PASSPHRASE, and GPG_PUBLIC_KEY verifies the signature.'

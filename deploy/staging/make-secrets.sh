#!/bin/bash
# Prints fresh random values for the secrets of the GitHub Environment "staging"
# (docs/deploy-staging.md). It writes no file: copy each value into GitHub (Settings ->
# Environments -> staging -> Environment secrets), then clear the terminal.
#
#   deploy/staging/make-secrets.sh                      the four server secrets
#   deploy/staging/make-secrets.sh --basic-auth [USER]  also a password for the whole site
#
# Run it on your own computer (Linux, macOS or WSL) or on the server. It needs openssl; the password
# of --basic-auth also needs htpasswd (apt install apache2-utils) or Docker.
set -euo pipefail

basic_auth=false
auth_user=staging
case "${1:-}" in
  "") ;;
  --basic-auth)
    basic_auth=true
    auth_user="${2:-staging}"
    ;;
  -h | --help)
    sed -n '2,11p' "$0"
    exit 0
    ;;
  *)
    printf 'Unknown option. Use --basic-auth [USER] or nothing.\n' >&2
    exit 2
    ;;
esac

command -v openssl > /dev/null || {
  printf 'make-secrets.sh needs openssl.\n' >&2
  exit 1
}

printf '# New values for the GitHub Environment "staging". Do not save them in a file or in Git.\n'
printf '# A new JWT_SECRET ends every login; a new APP_PEPPER ends the codes that were sent.\n\n'
# Base64 of 32 random bytes, as the API requires.
printf 'JWT_SECRET=%s\n' "$(openssl rand -base64 32)"
# At least 32 characters; hex, so nothing needs quoting anywhere.
printf 'APP_PEPPER=%s\n' "$(openssl rand -hex 32)"
# Letters and digits only: Redis reads it from a settings file.
printf 'REDIS_PASSWORD=%s\n' "$(openssl rand -hex 24)"
# Also type this one into the Razorpay Dashboard, in the webhook (docs/payments.md).
printf 'RAZORPAY_WEBHOOK_SECRET=%s\n' "$(openssl rand -hex 32)"

if [[ $basic_auth == true ]]; then
  [[ $auth_user =~ ^[A-Za-z0-9._-]{1,32}$ ]] || {
    printf 'The user name may have only letters, digits, dots, dashes and underscores.\n' >&2
    exit 2
  }
  password="$(openssl rand -hex 16)"
  if command -v htpasswd > /dev/null; then
    line="$(printf '%s' "$password" | htpasswd -niBC 12 "$auth_user")"
    hash="${line#*:}"
  elif command -v docker > /dev/null; then
    # Caddy reads the password from standard input when it is not a terminal.
    hash="$(printf '%s' "$password" | docker run --rm -i caddy:2.11.9-alpine caddy hash-password)"
  else
    printf 'For --basic-auth, install htpasswd (apt install apache2-utils) or Docker.\n' >&2
    exit 1
  fi
  printf '\n# The password for the whole site. Keep the password itself in a password manager;\n'
  printf '# GitHub gets only the user (a variable) and the hash (a secret).\n'
  printf 'STAGING_BASIC_AUTH_USER=%s\n' "$auth_user"
  printf 'STAGING_BASIC_AUTH_HASH=%s\n' "$hash"
  printf '# Password (not for GitHub): %s\n' "$password"
fi

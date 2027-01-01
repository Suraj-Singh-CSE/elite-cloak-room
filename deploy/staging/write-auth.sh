#!/bin/bash
# Writes auth.caddy for the Caddyfile to standard output: a password for the whole staging site when
# STAGING_BASIC_AUTH_HASH is set, or nothing when it is empty. Run by the deploy workflow.
#
# Razorpay's webhook and the health check stay open: Razorpay cannot send a password, and the
# workflow checks the health through Caddy. The webhook is protected by its signature instead.
set -euo pipefail

user="${STAGING_BASIC_AUTH_USER:-staging}"
hash="${STAGING_BASIC_AUTH_HASH:-}"

if [[ -z $hash ]]; then
  printf '# No password for the site: STAGING_BASIC_AUTH_HASH is not set.\n'
  exit 0
fi

[[ $user =~ ^[A-Za-z0-9._-]{1,32}$ ]] || {
  printf 'write-auth.sh: STAGING_BASIC_AUTH_USER may have only letters, digits, dots, dashes and underscores.\n' >&2
  exit 1
}
# A bcrypt hash, as make-secrets.sh makes it.
[[ $hash =~ ^\$2[abyx]\$[0-9]{2}\$[./A-Za-z0-9]{53}$ ]] || {
  printf 'write-auth.sh: STAGING_BASIC_AUTH_HASH is not a bcrypt hash (make-secrets.sh --basic-auth).\n' >&2
  exit 1
}

printf '# Written by the deploy workflow: a password for the whole site, except two addresses.\n'
printf '@protected not path /api/v1/payments/razorpay/webhook /api/v1/health\n'
printf 'basic_auth @protected {\n\t%s %s\n}\n' "$user" "$hash"

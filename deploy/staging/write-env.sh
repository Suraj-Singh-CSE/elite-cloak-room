#!/bin/bash
# Writes the .env of the staging server to standard output, from environment variables. Run by the
# deploy workflow on the GitHub runner, with the secrets of the Environment "staging"; the output
# goes to a file only the runner's user can read and is copied to /srv/ecr/.env on the server.
#
# Every value is checked and written in single quotes, which Docker Compose takes literally, so a
# value cannot add a line or refer to another variable. Nothing is echoed: an error names the
# variable, never its value.
set -euo pipefail

fail() {
  printf 'write-env.sh: %s\n' "$1" >&2
  exit 1
}

required=(
  STAGING_HOST IMAGE_PREFIX IMAGE_TAG
  SPRING_DATASOURCE_URL SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD
  REDIS_PASSWORD JWT_SECRET APP_PEPPER
)
optional=(
  APP_STAGING_FEATURE_OVERRIDES
  RAZORPAY_KEY_ID RAZORPAY_KEY_SECRET RAZORPAY_WEBHOOK_SECRET
)

for name in "${required[@]}"; do
  [[ -n ${!name:-} ]] || fail "$name is not set. Add it to the GitHub Environment \"staging\" (docs/deploy-staging.md)."
done
for name in "${required[@]}" "${optional[@]}"; do
  value="${!name:-}"
  [[ $value != *$'\n'* && $value != *$'\r'* && $value != *"'"* ]] \
    || fail "$name contains a line break or a single quote. Make a new value (deploy/staging/make-secrets.sh)."
done

# A few checks here so a mistake fails before anything changes on the server. The API checks the
# same and more when it starts.
[[ $STAGING_HOST =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$ ]] \
  || fail "STAGING_HOST must be a host name in lower case, such as 203-0-113-10.sslip.io, without https:// or a path."
[[ $IMAGE_TAG =~ ^[0-9a-f]{40}$ ]] || fail "IMAGE_TAG must be a full commit SHA."
[[ $SPRING_DATASOURCE_URL == jdbc:postgresql://* ]] \
  || fail "SPRING_DATASOURCE_URL must start with jdbc:postgresql:// (Neon shows postgresql://; see docs/deploy-staging.md)."
[[ $SPRING_DATASOURCE_URL =~ [?\&]sslmode=(require|verify-ca|verify-full)(\&|$) ]] \
  || fail "SPRING_DATASOURCE_URL must end with ?sslmode=require (or verify-full)."
[[ $SPRING_DATASOURCE_URL != *@* ]] \
  || fail "SPRING_DATASOURCE_URL must not contain the user or the password: they have their own secrets."
# Redis reads its password from a settings file, so only letters and digits (make-secrets.sh).
[[ $REDIS_PASSWORD =~ ^[A-Za-z0-9]{32,}$ ]] \
  || fail "REDIS_PASSWORD must be at least 32 letters and digits (make-secrets.sh)."
[[ ${#APP_PEPPER} -ge 32 ]] || fail "APP_PEPPER must be at least 32 characters (make-secrets.sh)."
if [[ -n ${RAZORPAY_KEY_ID:-} && $RAZORPAY_KEY_ID != rzp_test_* ]]; then
  fail "RAZORPAY_KEY_ID must be a test key (rzp_test_...). Staging never takes real money."
fi

printf '# Written by the deploy workflow. Do not edit: the next deployment replaces it.\n'
for name in "${required[@]}" "${optional[@]}"; do
  printf "%s='%s'\n" "$name" "${!name:-}"
done

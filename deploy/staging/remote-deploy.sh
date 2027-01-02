#!/bin/bash
# Runs on the staging server as the user deploy, started by the deploy workflow over SSH:
#
#   ssh deploy@<server> 'bash /srv/ecr/remote-deploy.sh <GitHub user>' < token
#
# Reads a short-lived GitHub token (the workflow's own, packages: read) from standard input, pulls the
# images, starts them and waits until they are healthy. The token is kept in a temporary Docker
# configuration that is deleted at the end, so no password to the registry stays on the server.
# Prints the state of the containers only, never their logs: the API writes OTP codes there.
set -euo pipefail

cd /srv/ecr
umask 077

user="${1:-}"
[[ $user =~ ^[A-Za-z0-9-]{1,39}(\[bot\])?$ ]] || {
  printf 'remote-deploy.sh: the first argument must be a GitHub user name.\n' >&2
  exit 1
}

# The new settings, copied next to the old ones, replace them in one step.
if [[ -f .env.new ]]; then
  chmod 600 .env.new
  mv -f .env.new .env
fi
[[ -f .env ]] || {
  printf 'remote-deploy.sh: /srv/ecr/.env is missing. Run the deploy workflow.\n' >&2
  exit 1
}
chmod 600 .env
[[ -f auth.caddy ]] || printf '# No password for the site.\n' > auth.caddy
chmod 644 Caddyfile auth.caddy compose.staging.yaml

DOCKER_CONFIG="$(mktemp -d)"
export DOCKER_CONFIG
trap 'rm -rf "$DOCKER_CONFIG"' EXIT

IFS= read -r token || true
[[ -n ${token:-} ]] || {
  printf 'remote-deploy.sh: no registry token on standard input.\n' >&2
  exit 1
}
printf '%s' "$token" | docker login ghcr.io --username "$user" --password-stdin > /dev/null
unset token

compose=(docker compose --file compose.staging.yaml)
"${compose[@]}" pull --quiet
# Waits for the health checks of the website, the API and Redis.
if ! "${compose[@]}" up --detach --remove-orphans --wait --wait-timeout 300; then
  "${compose[@]}" ps --all --format 'table {{.Service}}\t{{.State}}\t{{.Health}}\t{{.Status}}'
  printf 'remote-deploy.sh: a container did not become healthy. On the server: docker compose --file /srv/ecr/compose.staging.yaml logs api\n' >&2
  exit 1
fi
"${compose[@]}" ps --format 'table {{.Service}}\t{{.State}}\t{{.Health}}\t{{.Image}}'

# Images that no container uses and that are older than two weeks. An older commit can always be
# built and deployed again.
docker image prune --all --force --filter 'until=336h' > /dev/null

#!/bin/bash
# Docker's health check of the API image: GET /api/v1/health must answer 200 with "UP". The image
# has no curl, so bash's /dev/tcp sends the request. Nothing secret is sent or printed.
set -euo pipefail

# The port the API listens on: SERVER_PORT, else PORT (set by most platforms), else 8080.
port="${SERVER_PORT:-${PORT:-8080}}"
[[ $port =~ ^[0-9]{1,5}$ ]] || exit 1

exec 3<>"/dev/tcp/127.0.0.1/$port"
printf 'GET /api/v1/health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n' >&3
response="$(timeout 5 cat <&3)"
exec 3<&-

[[ $response == "HTTP/1.1 200"* && $response == *'"status":"UP"'* ]]

#!/bin/bash
# Docker's health check of the API image: GET /api/v1/health must answer 200 with "UP". The image
# has no curl, so bash's /dev/tcp sends the request. Nothing secret is sent or printed.
set -euo pipefail

exec 3<>/dev/tcp/127.0.0.1/8080
printf 'GET /api/v1/health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n' >&3
response="$(timeout 5 cat <&3)"
exec 3<&-

[[ $response == "HTTP/1.1 200"* && $response == *'"status":"UP"'* ]]

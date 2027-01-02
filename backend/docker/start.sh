#!/bin/bash
# Starts the API in its image (backend/Dockerfile). The same image runs on every platform
# (docs/deployment-contract.md); only the memory it is given differs, so the settings of the JVM
# follow that memory:
#
# - The heap is a share of the memory (MaxRAMPercentage), so it grows with a bigger machine.
# - With 1 GB or less (Render's free 512 MB), the JVM also uses the Serial collector, the quick
#   compiler only, and caps for class metadata, compiled code, direct buffers and thread stacks,
#   so that everything together stays below the limit.
#
# The memory is read from the container's cgroup. JVM_MEMORY_LIMIT_MB (a number of MB) tells it
# instead, for a platform whose limit the container cannot see. JAVA_OPTS is added last, so any
# flag there wins over these. Nothing secret is read or printed here.
set -euo pipefail

fail() {
  printf 'start.sh: %s\n' "$1" >&2
  exit 64
}

limit_mb="${JVM_MEMORY_LIMIT_MB:-}"
if [[ -n $limit_mb ]]; then
  [[ $limit_mb =~ ^[1-9][0-9]{2,6}$ ]] || fail "JVM_MEMORY_LIMIT_MB must be a number of MB, such as 512."
else
  raw=""
  if [[ -r /sys/fs/cgroup/memory.max ]]; then
    raw="$(< /sys/fs/cgroup/memory.max)"
  elif [[ -r /sys/fs/cgroup/memory/memory.limit_in_bytes ]]; then
    raw="$(< /sys/fs/cgroup/memory/memory.limit_in_bytes)"
  fi
  # "max", or a huge number for no limit at all.
  if [[ $raw =~ ^[0-9]{1,16}$ ]] && ((raw < 1024 ** 4)); then
    limit_mb=$((raw / 1024 / 1024))
  fi
fi

flags=(
  -XX:+ExitOnOutOfMemoryError
  # No performance files in /tmp (the root file system is read-only).
  -XX:-UsePerfData
  -Djava.io.tmpdir=/tmp
)
if [[ -n ${JVM_MEMORY_LIMIT_MB:-} ]]; then
  flags+=("-XX:MaxRAM=${limit_mb}m")
fi
if [[ -n $limit_mb ]] && ((limit_mb <= 1024)); then
  flags+=(
    -XX:MaxRAMPercentage=50
    -XX:InitialRAMPercentage=15
    -XX:+UseSerialGC
    -XX:TieredStopAtLevel=1
    -XX:MaxMetaspaceSize=160m
    -XX:ReservedCodeCacheSize=48m
    -XX:MaxDirectMemorySize=32m
    -Xss512k
  )
else
  flags+=(
    -XX:MaxRAMPercentage=65
    -XX:InitialRAMPercentage=25
  )
fi

extra=()
if [[ -n ${JAVA_OPTS:-} ]]; then
  read -r -a extra <<< "$JAVA_OPTS"
fi

exec java "${flags[@]}" "${extra[@]}" -jar /app/api.jar

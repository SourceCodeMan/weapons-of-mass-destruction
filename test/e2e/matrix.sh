#!/usr/bin/env bash
# Run the suite against several Paper versions in parallel.
# usage: JAVA=... GUARD=... JARS=<dir with paper-<v>.jar, viaversion.jar, viabackwards.jar> ./matrix.sh <plugin.jar> <outdir> [versions...]
set -u
cd "$(dirname "$0")"
jar=$1; out=$2; shift 2; mkdir -p "$out"
[ $# -eq 0 ] && set -- 1.21 1.21.1 1.21.4 1.21.11 26.2
port=25701
for v in "$@"; do
  client=$v; extra=""
  [ "$v" = 1.21 ] && client=1.21.1                       # same network protocol
  # No bot client speaks 26.2 yet, so a 26.1 client joins through ViaVersion/ViaBackwards.
  [ "$v" = 26.2 ] && client=26.1 && extra="$JARS/viaversion.jar,$JARS/viabackwards.jar"
  node run.mjs --jar "$jar" --paper "$JARS/paper-$v.jar" --java "$JAVA" --client "$client" \
    --extra "$extra" --guard "$GUARD" --port $port > "$out/$v.txt" 2>&1 &
  port=$((port + 1))
done
wait
for v in "$@"; do echo "== $v: $(tail -1 "$out/$v.txt")"; done

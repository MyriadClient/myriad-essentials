#!/usr/bin/env bash
# Builds the ClockWatch plugin into the Folia server's plugins folder (needs the server's first start for its libraries).
set -euo pipefail
cd "$(dirname "$0")"
source ../versions.env
out=$(mktemp -d)
cp=$(find ../server/versions ../server/libraries -name '*.jar' | tr '\n' ':')
"${JAVA%/java}/javac" -d "$out" -cp "$cp" -proc:none --release 21 src/dev/myriadclient/foliatest/ClockWatch.java
cp plugin.yml "$out/"
# Compiled against the server's own (Mojang) names: tell Paper not to remap it.
printf 'paperweight-mappings-namespace: mojang\n' > "$out/manifest.txt"
"${JAVA%/java}/jar" --create --file ../server/plugins/clockwatch.jar --manifest "$out/manifest.txt" -C "$out" dev -C "$out" plugin.yml
rm -rf "$out"
echo "built server/plugins/clockwatch.jar"

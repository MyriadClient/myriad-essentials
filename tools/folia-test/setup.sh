#!/usr/bin/env bash
# Downloads Folia and the plugins and writes a 2b2t-like config (the same as grim-test's). Safe to re-run; the world is kept.
set -euo pipefail
cd "$(dirname "$0")"
source versions.env

mkdir -p server/plugins
fetch() { [[ -f "$2" ]] || { echo "downloading $(basename "$2")"; curl -sSfL -o "$2" "$1"; }; }
fetch "$FOLIA_URL" server/folia.jar
# Grim, ViaVersion and ViaBackwards all declare folia-supported. grim-test's AnswerClicks plugin doesn't (it's left out).
for url in "$GRIM_URL" "$VIAVERSION_URL" "$VIABACKWARDS_URL"; do fetch "$url" "server/plugins/$(basename "$url")"; done

echo "eula=true" > server/eula.txt

# As grim-test: hard survival, PvP, no spawn protection, Nether and End, view 8 / simulation 6. Offline mode so dev
# clients (no Microsoft login) can join. The overworld is a superflat of one white concrete layer with no structures, to
# build test contraptions on (not 2b2t's terrain: a new world takes this only when the old one is deleted).
umask 077
RCON_PASSWORD=$(python3 -c 'import secrets; print(secrets.token_hex(24))')
touch server/server.properties
chmod 600 server/server.properties
cat > server/server.properties <<'PROPS'
server-ip=127.0.0.1
level-type=minecraft\:flat
generator-settings={"layers":[{"block":"minecraft:white_concrete","height":1}],"biome":"minecraft:plains","structure_overrides":[],"features":false,"lakes":false}
generate-structures=false
PROPS
cat >> server/server.properties <<PROPS
online-mode=false
enforce-secure-profile=false
server-port=$PORT
enable-rcon=true
rcon.port=$RCON_PORT
rcon.password=$RCON_PASSWORD
broadcast-rcon-to-ops=false
level-name=world
level-seed=-4172144997902289642
gamemode=survival
force-gamemode=false
difficulty=hard
pvp=true
spawn-protection=0
allow-nether=true
allow-flight=false
view-distance=8
simulation-distance=6
max-players=20
motd=Folia test server (2b2t-like)
network-compression-threshold=256
enable-command-block=true
PROPS
echo "set up in $(pwd)/server"

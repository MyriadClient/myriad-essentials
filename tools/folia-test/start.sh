#!/usr/bin/env bash
# Starts the Folia server in the background.
set -euo pipefail
cd "$(dirname "$0")"
source versions.env
[[ -f server/folia.jar ]] || ./setup.sh
if ./cmd list >/dev/null 2>&1; then echo "already running"; exit 0; fi

grim_config=server/plugins/GrimAC/config.yml
if [[ -f "$grim_config" ]]; then
	# Every flag in the console log, and no update check (as grim-test).
	sed -i -E '/^alerts:/,/^[^ #]/ s/^([ \t]+print-to-console:) \w+/\1 true/; /^verbose:/,/^[^ #]/ s/^([ \t]+print-to-console:) \w+/\1 true/; s/^check-for-updates: \w+/check-for-updates: false/' "$grim_config"
fi
# Like 2b2t's Grim (see grim-test's README): ops' inventory clicks over held keys are flagged, not cancelled.
if ! grep -q '^myriad.like2b2t:' server/permissions.yml 2>/dev/null; then
	cat >> server/permissions.yml <<'YML'
myriad.like2b2t:
  default: op
  children:
    grim.nomodifypacket.multiactionsc: true
YML
fi

cd server
nohup "$JAVA" -Xms2G -Xmx3G -jar folia.jar nogui > console.log 2>&1 < /dev/null &
echo $! > server.pid
cd ..
echo -n "starting"
for _ in $(seq 1 180); do
	if grep -q 'Done (' server/console.log 2>/dev/null; then echo; echo "up on localhost:$PORT"; exit 0; fi
	if ! kill -0 "$(cat server/server.pid)" 2>/dev/null; then echo; echo "server exited:"; tail -20 server/console.log; exit 1; fi
	echo -n "."; sleep 1
done
echo; echo "still starting; see server/console.log"

#!/usr/bin/env bash
# Builds PanelDaemon, the box service, and starts it on the phone (over adb): the phone's panel stays dark while a
# TV shows it, Android draws at the TV's own resolution (or the one chosen in the home screen's Control Center),
# the keyboard is LeanKeyboard's (made for a remote) while a TV is plugged in, and the Control Center can put the box
# to sleep on a timer.
# Run it once after each restart of the phone: ./install.sh [adb serial, e.g. 192.168.1.122:5555]
set -euo pipefail
cd "$(dirname "$0")"
ADB=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}
D8=$(ls -d "$HOME"/Android/Sdk/build-tools/*/ | sort -V | tail -1)d8
SERIAL=${1:+-s $1}

out=$(mktemp -d)
"$JAVA_HOME/bin/javac" --release 8 -nowarn -d "$out" PanelDaemon.java 2>/dev/null
"$D8" --min-api 24 --output "$out" "$out"/*.class
$ADB $SERIAL push "$out/classes.dex" /data/local/tmp/nimbus-panel.dex >/dev/null
rm -r "$out"

# One copy only: stop the old one (by process name: "pkill -f" would also match this very shell command), then
# start detached so it outlives this adb session.
$ADB $SERIAL shell 'for p in $(pidof nimbus-panel); do kill $p; done; sleep 1;
  CLASSPATH=/data/local/tmp/nimbus-panel.dex setsid nohup app_process / --nice-name=nimbus-panel PanelDaemon \
    > /data/local/tmp/nimbus-panel.log 2>&1 < /dev/null &'
# The Control Center's "Ne pas déranger" switch: the home screen may change Do Not Disturb (kept across restarts).
$ADB $SERIAL shell cmd notification allow_dnd fr.spookiss.nimbus.home || true
sleep 2
$ADB $SERIAL shell 'pidof nimbus-panel >/dev/null && echo "nimbus-panel lancé" || { echo "échec :"; cat /data/local/tmp/nimbus-panel.log; }'

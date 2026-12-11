#!/usr/bin/env bash
# Builds SteamPad and starts it on the phone (over adb): the Steam Controller (2026, through its Puck receiver)
# then shows up as a real gamepad instead of a keyboard and a mouse.
# Run it after a change of SteamPad.java: ./install.sh [adb serial, e.g. 192.168.1.122:5555]
# After a restart of the phone, the home screen starts it again by itself (home/panel/boot.sh).
set -euo pipefail
cd "$(dirname "$0")"
ADB=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
ANDROID_JAR=$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
D8=$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)d8
SERIAL=${1:+-s $1}

out=$(mktemp -d)
"$JAVA_HOME/bin/javac" --release 8 -nowarn -cp "$ANDROID_JAR" -d "$out" SteamPad.java 2>&1 | grep -v "^warning\|^Note\|^1 warning" || true
"$D8" --min-api 24 --lib "$ANDROID_JAR" --output "$out" "$out"/*.class
$ADB $SERIAL push "$out/classes.dex" /data/local/tmp/nimbus-steampad.dex >/dev/null
rm -r "$out"

# One copy only: stop the old one (by process name: "pkill -f" would also match this very shell command), then
# start detached so it outlives this adb session.
$ADB $SERIAL shell 'for p in $(pidof nimbus-steampad); do kill $p; done; sleep 1;
  CLASSPATH=/data/local/tmp/nimbus-steampad.dex setsid nohup app_process / --nice-name=nimbus-steampad SteamPad \
    > /data/local/tmp/nimbus-steampad.log 2>&1 < /dev/null &'
sleep 3
$ADB $SERIAL shell 'pidof nimbus-steampad >/dev/null && { echo "nimbus-steampad lancé"; cat /data/local/tmp/nimbus-steampad.log; } || { echo "échec :"; cat /data/local/tmp/nimbus-steampad.log; }'

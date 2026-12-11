# Starts the box's services when they are not running: the box service (PanelDaemon) and the controller service
# (SteamPad). The home screen runs it through the phone's own adb, with the rights of adb's shell, after a restart of
# the phone or whenever one of them stopped (BoxStarter.java). panel/install.sh puts it in /data/local/tmp.
# By hand: adb shell sh /data/local/tmp/nimbus-boot.sh
cd /data/local/tmp || exit 1

start() { # process name, dex, main class
    if pidof "$1" >/dev/null; then echo "$1 déjà lancé"; return; fi
    if [ ! -f "$2" ]; then echo "$1 absent ($2)"; return; fi
    # Detached, so it outlives this adb session.
    CLASSPATH=/data/local/tmp/$2 setsid nohup app_process / --nice-name="$1" "$3" \
        > "/data/local/tmp/$1.log" 2>&1 < /dev/null &
    echo "$1 lancé"
}

start nimbus-panel nimbus-panel.dex PanelDaemon
start nimbus-steampad nimbus-steampad.dex SteamPad
# The Control Center's "Ne pas déranger" switch (kept by Android, asked again in case the home screen was reinstalled).
cmd notification allow_dnd fr.spookiss.nimbus.home >/dev/null 2>&1
exit 0

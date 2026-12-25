#!/usr/bin/env bash
# Manage your own DirtCheck library plants over adb, without reinstalling the app.
#
#   tools/plants.sh add plant.json        add or replace plants from a file (object or array)
#   tools/plants.sh add '{"name":...}'    ...or straight from JSON text
#   tools/plants.sh remove "Turmeric"     remove one of your added plants
#   tools/plants.sh list                  list your added plants
#   tools/plants.sh pull [file]           copy your plants.json off the phone (default: plants.json)
#   tools/plants.sh template              print an example entry to start from
#   tools/plants.sh sync [file]           update the phone's built-in library from the repo's
#                                         library/plants.json (or file), no reinstall needed
#   tools/plants.sh unsync                go back to the library the installed app was built with
#
# Pick a phone with -s SERIAL (or ANDROID_SERIAL) when more than one is connected.
# New plants show up the next time the library is opened. A sync lasts until an app version
# with a different library is installed, which already contains what was synced.
set -euo pipefail

PKG=com.odiousapps.dirtcheck
RECEIVER="$PKG/.PlantAdbReceiver"
ADB=${ADB:-adb}
command -v "$ADB" >/dev/null || ADB=/opt/android-sdk-linux/platform-tools/adb

serial=()
if [[ ${1:-} == -s ]]; then serial=(-s "$2"); shift 2; fi
adb_() { "$ADB" "${serial[@]}" "$@"; }

# Sends a broadcast and prints the app's answer; exits non-zero on an error.
send() {
    local out data code
    out=$(adb_ shell am broadcast -n "$RECEIVER" "$@" 2>&1)
    code=$(sed -n 's/.*result=\([0-9-]*\).*/\1/p' <<<"$out" | tail -1)
    data=$(sed -n 's/.*data="\(.*\)".*/\1/p' <<<"$out" | tail -1)
    if [[ -z $data ]]; then
        echo "No answer from DirtCheck. Is it installed on this phone?" >&2
        echo "$out" >&2
        exit 2
    fi
    echo "$data"
    [[ $code == 0 ]]
}

case ${1:-} in
    add)
        [[ $# -ge 2 ]] || { echo "usage: $0 add plant.json | '{...json...}'" >&2; exit 1; }
        if [[ -f $2 ]]; then json=$(cat "$2"); else json=$2; fi
        # Base64 avoids every quoting problem between here, adb and the phone's shell.
        send -a $PKG.PLANT_ADD --es json64 "$(printf '%s' "$json" | base64 | tr -d '\n')"
        ;;
    remove)
        [[ $# -ge 2 ]] || { echo "usage: $0 remove \"Plant name\"" >&2; exit 1; }
        send -a $PKG.PLANT_REMOVE --es name "'${2//\'/\'\\\'\'}'"
        ;;
    list)
        send -a $PKG.PLANT_LIST
        ;;
    pull)
        out=${2:-plants.json}
        adb_ exec-out cat /sdcard/Android/data/$PKG/files/plants.json > "$out" && echo "Saved $out"
        ;;
    sync)
        lib=${2:-$(dirname "$0")/../library/plants.json}
        [[ -f $lib ]] || { echo "No such file: $lib" >&2; exit 1; }
        adb_ push "$lib" /sdcard/Android/data/$PKG/files/library-incoming.json >/dev/null 2>&1 \
            || { echo "Couldn't copy $lib to the phone. Is DirtCheck installed, and has it been opened once?" >&2; exit 2; }
        send -a $PKG.LIBRARY_SYNC
        ;;
    unsync)
        send -a $PKG.LIBRARY_SYNC --ez reset true
        ;;
    template)
        cat <<'JSON'
{
  "name": "Turmeric",
  "category": "Herbs",
  "ph": [5.5, 6.5],
  "temp": [22, 32],
  "water": "MOIST",
  "feed": "HEAVY",
  "salt": "SENSITIVE",
  "note": "Care tip shown in the preview",
  "stages": "ROOT",
  "germ": [22, 30],
  "dryOff": true,
  "aliases": ["curcuma"],
  "targets": { "salinity": [null, 300] }
}
JSON
        cat >&2 <<'HELP'

Required: name, category, ph, temp, water, feed, salt.
  water:  VERY_DRY, DRY, MODERATE, MOIST, WET
  feed:   LOW_P, LIGHT, MEDIUM, HEAVY
  salt:   SENSITIVE, MODERATE, TOLERANT
  stages: FRUITING, BULB, ROOT (leave out for one set of targets all season)
  targets: exact [min, max] per reading (moisture, temperature, ec, ph, n, p, k, salinity, tds),
           null for no limit; overrides what water/feed/salt would give.
A plant with the same name as a built-in one replaces it.
HELP
        ;;
    *)
        sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
        exit 1
        ;;
esac

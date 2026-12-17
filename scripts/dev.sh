#!/usr/bin/env bash
# Try a change without building an image: replace single files of the installed one, through
# Waydroid's overlay folder. Runs on the PC that runs Waydroid.
#
#   dev.sh standin            compile the stand-in here and install it
#   dev.sh mesa               install the Mesa that scripts/mesa.sh built
#   dev.sh push FILE PATH     install any file, e.g.  push x.so vendor/lib64/libx.so
#   dev.sh list               what's replaced now
#   dev.sh clear              remove all of it: the image's own files are back
#   dev.sh jars               fetch the Android classes the stand-in is compiled against (once,
#                             and again after the tree has moved to another Android)
#
# Changes show after a session restart. Clear before installing a new image: replaced files stay
# on top of any image. Needs, in dev.env (not in git) or the environment:
#   JAVA_HOME    a JDK (21 or newer)
#   D8           the Android SDK's d8 (build-tools)
#   BUILD_ROOT   the source tree, built once, and DIST_DIR, its output folder (jars, mesa);
#                config.env has the defaults
#   BUILD_HOST   ssh name of the machine they're on, if it isn't this one
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"
if [ -f "$here/dev.env" ]; then . "$here/dev.env"; fi
cache="${XDG_CACHE_HOME:-$HOME/.cache}/recess-image"
overlay=/var/lib/waydroid/overlay
record=/var/lib/waydroid/recess-dev-files  # one path a line, in the overlay
need() { [ -n "${!1:-}" ] || { echo "set $1 in $here/dev.env" >&2; exit 1; }; }

push() {  # FILE PATH
    local path="${2#/}"
    case "$path" in
        system/*|vendor/*) ;;
        *) echo "not in system/ or vendor/: $path" >&2; exit 1 ;;
    esac
    case "/$path/" in */../*) echo "no .. in $path" >&2; exit 1 ;; esac
    # What `recess android setup` installed isn't ours to replace, or to remove later.
    if [ -e "$overlay/$path" ] && ! grep -qxF "$path" "$record" 2>/dev/null; then
        echo "$overlay/$path is there already, and isn't from this script" >&2; exit 1
    fi
    local mode=644
    case "$path" in */bin/*) mode=755 ;; esac
    sudo install -D -m "$mode" "$1" "$overlay/$path"
    grep -qxF "$path" "$record" 2>/dev/null || echo "$path" | sudo tee -a "$record" >/dev/null
    echo "installed /$path; restart the session to use it"
}

standin() {
    need JAVA_HOME; need D8
    local jars="$cache/jars" work
    [ -f "$jars/services.core.jar" ] || jars
    work="$(mktemp -d)"
    trap "rm -rf '$work'" EXIT
    mkdir "$work/classes"
    local cp; cp="$(printf '%s:' "$jars"/*.jar)"
    find "$here/vendor/recess/standin/src" -name '*.java' -print0 | xargs -0 \
        "$JAVA_HOME/bin/javac" -nowarn -proc:none -implicit:none --release 21 -cp "$cp" \
        -d "$work/classes"
    # No --lib: it would only tell d8 how to support Androids older than ours.
    find "$work/classes" -name '*.class' -print0 | PATH="$JAVA_HOME/bin:$PATH" xargs -0 \
        "$D8" --release --min-api 34 --output "$work/recess-standin.jar"
    mkdir -p "$cache"
    cp "$work/recess-standin.jar" "$cache/recess-standin.jar"
    echo "built $cache/recess-standin.jar"
}

jars() {
    rm -rf "$cache/jars.new"; mkdir -p "$cache/jars.new"
    ${BUILD_HOST:+ssh "$BUILD_HOST"} bash -s "$BUILD_ROOT" <<'EOF' | tar -xf - -C "$cache/jars.new"
set -eu
i="$1/out/soong/.intermediates"; t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
add() { [ -e "$t/${1##*/}" ] || cp "$1" "$t/"; }
add "$i/frameworks/base/services/core/services.core/android_common/turbine-combined/services.core.jar"
add "$i/frameworks/base/framework-minus-apex-headers/android_common/turbine-combined/framework.jar"
{ find "$i"/libcore/core-*/android_common "$i/libcore/mmodules" -name '*.jar' -path '*turbine-combined*'
  find "$i/packages/modules" -maxdepth 7 -name 'framework-*.impl.jar' -path '*turbine-combined*'
} 2>/dev/null | while read -r jar; do add "$jar"; done
tar -C "$t" -cf - .
EOF
    [ -f "$cache/jars.new/services.core.jar" ] || { echo "no jars: was the tree ever built?" >&2; exit 1; }
    rm -rf "$cache/jars"; mv "$cache/jars.new" "$cache/jars"
    echo "fetched $(ls "$cache/jars" | wc -l) jars"
}

mesa() {
    mkdir -p "$cache/mesa"
    # Compared by content: every build gives all the files a new date.
    rsync -rc --delete --info=progress2 "${BUILD_HOST:+$BUILD_HOST:}$DIST_DIR/mesa/" "$cache/mesa/" || {
        echo "no Mesa there? Run scripts/mesa.sh${BUILD_HOST:+ on $BUILD_HOST} first" >&2; exit 1; }
    echo "fetched Mesa $(cat "$cache/mesa/VERSION")"
}

push_mesa() {
    local path
    while read -r path; do push "$cache/mesa/$path" "$path"; done \
        < <(cd "$cache/mesa" && find vendor -type f | sort)
}

case "${1:-}" in
    mesa)
        mesa
        [ "${2:-}" = --fetch-only ] || push_mesa ;;
    standin)
        standin
        [ "${2:-}" = --build-only ] || push "$cache/recess-standin.jar" system/framework/recess-standin.jar ;;
    push) [ $# -eq 3 ] || { sed -n '2,24p' "$0"; exit 1; }; push "$2" "$3" ;;
    list) cat "$record" 2>/dev/null || true ;;
    clear)
        [ -f "$record" ] || { echo "nothing replaced"; exit 0; }
        while read -r path; do sudo rm -f "$overlay/$path"; echo "removed /$path"; done < "$record"
        sudo rm -f "$record" ;;
    jars) jars ;;
    *) sed -n '2,24p' "$0"; exit 1 ;;
esac

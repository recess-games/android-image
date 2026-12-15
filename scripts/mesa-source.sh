#!/usr/bin/env bash
# Take the tree's Mesa to MESA_VERSION, compiled with MESA_CLANG (see config.env). Run on a
# patched tree, by sync.sh and mesa.sh.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"
mesa="$BUILD_ROOT/external/mesa3d"
# Committed, as patches are: the next sync drops it, and mesa-tools.sh looks at the commit.
commit() {
    git -C "$mesa" -c user.name="recess builder" -c user.email=builder@localhost commit -q -a -m "$1"
}

# WayDroid-ATV's branch trails Mesa's releases: what Mesa changed since goes on top of it.
has="$(cat "$mesa/VERSION")"
if [ -n "$MESA_VERSION" ] && [ "$has" != "$MESA_VERSION" ]; then
    if [ "${has%.*}" != "${MESA_VERSION%.*}" ]; then
        echo "the tree has Mesa $has: MESA_VERSION=$MESA_VERSION has to be of the same series" >&2
        exit 1
    fi
    if [ -z "${MESA_EXACT:-}" ] && [ "$(printf '%s\n' "$has" "$MESA_VERSION" | sort -V | tail -1)" = "$has" ]; then
        echo "the tree's Mesa $has is newer than MESA_VERSION=$MESA_VERSION: keeping it"
    else
        git -C "$mesa" fetch -q --depth=1 https://gitlab.freedesktop.org/mesa/mesa.git \
            "refs/tags/mesa-$has:refs/tags/mesa-$has" \
            "refs/tags/mesa-$MESA_VERSION:refs/tags/mesa-$MESA_VERSION"
        git -C "$mesa" diff --binary "mesa-$has" "mesa-$MESA_VERSION" -- . ':!.pick_status.json' ':!docs' |
            git -C "$mesa" apply --index --whitespace=nowarn
        commit "Mesa $MESA_VERSION instead of $has"
    fi
fi

# Only what compiles Mesa's code changes: the linker stays the tree's, since the tree's libraries
# are bitcode an older one can't read. Clang would take the one next to itself for C.
if [ -n "$MESA_CLANG" ]; then
    [ -x "$BUILD_ROOT/prebuilts/clang/host/linux-x86/$MESA_CLANG/bin/clang" ] || {
        echo "no compiler $MESA_CLANG in the tree; see MESA_CLANG in config.env" >&2; exit 1; }
    mk="$mesa/android/mesa3d_cross.mk"
    sed -i '\|"endian = .little.*aosp_cross$|a\
\tsed -i -E -e "/^ *(c|cpp|c_args|cpp_args) = /s#(host/linux-x86/)clang-r[0-9a-z]+/#\\1'"$MESA_CLANG"'/#g" \\\
\t\t-e "/^ *c_link_args = /s#\\[#['"'-B\$(AOSP_ABSOLUTE_PATH)/\$(LLVM_PREBUILTS_PATH)'"', #" $(dir $@)/aosp_cross' "$mk"
    grep -q "$MESA_CLANG" "$mk" || { echo "couldn't set the compiler in $mk" >&2; exit 1; }
    commit "Compile with $MESA_CLANG"
fi
echo "Mesa $(cat "$mesa/VERSION"), compiled with ${MESA_CLANG:-the default compiler}"

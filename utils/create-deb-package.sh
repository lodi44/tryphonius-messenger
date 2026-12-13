#!/bin/bash
#
# Builds the Debian package and puts it into dist/ under a name that says what it is.
#
# The product target is Debian (13/trixie); Ubuntu users install the same file. pinpit
# knows the Debian release names but not trixie yet, so the package is built against the
# bookworm template and named for the release it is meant for. That template is also the
# only one that produces a complete `Depends:` line (libc6, libexpat1, libnotify4,
# xdg-utils, zlib1g) - the Ubuntu templates map those ldd hits away.
#
#   ./utils/create-deb-package.sh            # build, check, smoke test, copy to dist/
#   SKIP_BUILD=1 ./utils/create-deb-package.sh

set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${VERSION:-$(sed -n 's/^val versionCode = "\(.*\)"/\1/p' "$REPO_DIR/briar-desktop/build.gradle.kts")}"
BUILD_TYPE="${BUILD_TYPE:-snapshot}"
TARGET_RELEASE="${TARGET_RELEASE:-13}"
DEB_DIR="$REPO_DIR/briar-desktop/build/pinpit/binaries/main-default/linux/x64/deb"
DIST="$REPO_DIR/dist"

if [ -z "$VERSION" ]; then
    echo "error: could not read versionCode from briar-desktop/build.gradle.kts" >&2
    exit 1
fi

in_deb="$DEB_DIR/tryphonius-debian-bookworm-x64-$VERSION-$BUILD_TYPE.deb"
out_deb="$DIST/tryphonius-debian-$TARGET_RELEASE-x64-$VERSION-$BUILD_TYPE.deb"

if [ "${SKIP_BUILD:-0}" != "1" ]; then
    echo "Building the Debian package ..."
    (cd "$REPO_DIR" && ./gradlew pinpitPackageDefaultDebDebianBookwormX64)
fi

[ -f "$in_deb" ] || { echo "error: $in_deb was not produced" >&2; exit 1; }

echo
echo "Checking the package metadata ..."
depends=$(dpkg-deb -f "$in_deb" Depends)
echo "  Depends: $depends"
missing=""
for pkg in $(echo "$depends" | tr ',' '\n' | sed 's/([^)]*)//g; s/ //g'); do
    # capture first: grep -q closes the pipe early, which trips `set -o pipefail`
    policy=$(LC_ALL=C apt-cache policy "$pkg" 2>/dev/null || true)
    case "$policy" in
    *"Candidate: (none)"*|"") missing="$missing $pkg" ;;
    esac
done
if [ -n "$missing" ]; then
    echo "error: these dependencies do not resolve on this system:$missing" >&2
    exit 1
fi
echo "  every dependency resolves here ($(dpkg --print-architecture), Debian $(cat /etc/debian_version 2>/dev/null || echo '?'))"

echo
echo "Smoke testing the packaged launcher ..."
# /tmp is often mounted noexec, so unpack somewhere that can execute the launcher;
# a fresh CI runner has no ~/.cache yet
cache_dir="${XDG_CACHE_HOME:-$HOME/.cache}"
mkdir -p "$cache_dir"
testdir=$(mktemp -d "$cache_dir/tryphonius-pkgtest.XXXXXX")
trap 'rm -rf "$testdir"' EXIT
dpkg-deb -x "$in_deb" "$testdir"
"$testdir/opt/tryphonius/bin/Tryphonius" --version

mkdir -p "$DIST"
cp "$in_deb" "$out_deb"
echo
echo "Created $out_deb"
sha256sum "$out_deb"

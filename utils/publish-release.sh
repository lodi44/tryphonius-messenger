#!/bin/bash
#
# Creates the GitHub release for Tryphonius and uploads the Linux packages as assets.
#
# GitHub release assets can only be created through the REST API, not through git, so a
# token is required. Use a *fine-grained* token limited to this repository:
#
#   https://github.com/settings/personal-access-tokens/new
#     Repository access : Only select repositories -> lodi44/tryphonius-messenger
#     Permissions       : Repository permissions -> Contents: Read and write
#     Expiration        : 7 days
#
# Put it into a file (never on the command line, so it does not end up in the shell
# history) and delete the file afterwards:
#
#   mkdir -p ~/.config/tryphonius
#   install -m 600 /dev/null ~/.config/tryphonius/token
#   cat > ~/.config/tryphonius/token     # paste token, then Ctrl-D
#
#   ./utils/publish-release.sh           # or: GITHUB_TOKEN=... ./utils/publish-release.sh
#
# After a successful run the token can be revoked; the file is not needed any more.
#
#   FORCE=1 ./utils/publish-release.sh   # replace already uploaded assets
#
# The release name and description are always synced from dist/RELEASE_NOTES-<tag>.md, and
# existing assets with the same name are replaced only with FORCE=1 (otherwise identical
# sizes are treated as already uploaded).

set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OWNER_REPO="lodi44/tryphonius-messenger"
API="https://api.github.com"

# Version comes from the tag on HEAD, or from VERSION/TAG in the environment, so that a
# release only needs a tag - the file names below are built from the same number.
if [ -z "${TAG:-}" ]; then
    TAG="$(git -C "$REPO_DIR" describe --tags --abbrev=0 2>/dev/null || true)"
fi
VERSION="${VERSION:-${TAG#v}}"
if [ -z "${VERSION:-}" ]; then
    echo "error: could not work out the version; tag the commit or set VERSION=x.y.z" >&2
    exit 1
fi
TAG="v$VERSION"
TITLE="Tryphonius $VERSION"
NOTES="$REPO_DIR/dist/RELEASE_NOTES-$TAG.md"
DIST="$REPO_DIR/dist"

ASSETS=(
    "tryphonius-ubuntu-24.04-x64-$VERSION-snapshot.deb"
    "tryphonius-$VERSION-1-x86_64.pkg.tar.zst"
)

# ---------------------------------------------------------------- token handling
TOKEN_FILE="${TOKEN_FILE:-$HOME/.config/tryphonius/token}"
if [ -z "${GITHUB_TOKEN:-}" ] && [ -r "$TOKEN_FILE" ]; then
    GITHUB_TOKEN=$(tr -d '[:space:]' < "$TOKEN_FILE")
fi
if [ -z "${GITHUB_TOKEN:-}" ]; then
    echo "error: no GitHub token found." >&2
    echo "       set GITHUB_TOKEN or create $TOKEN_FILE (see the header of this script)" >&2
    exit 1
fi
export GITHUB_TOKEN

api() {
    curl -sS -H "Authorization: Bearer $GITHUB_TOKEN" \
        -H "Accept: application/vnd.github+json" \
        -H "X-GitHub-Api-Version: 2022-11-28" "$@"
}

# ---------------------------------------------------------------- preconditions
echo "Checking token ..."
if ! api "$API/repos/$OWNER_REPO" | jq -e '.permissions.push == true' >/dev/null 2>&1; then
    echo "error: token cannot write to $OWNER_REPO (needs Contents: Read and write)." >&2
    api "$API/repos/$OWNER_REPO" | jq -r '.message? // empty' >&2 || true
    exit 1
fi

for file in "${ASSETS[@]}"; do
    [ -f "$DIST/$file" ] || { echo "error: missing asset $DIST/$file" >&2; exit 1; }
done
[ -f "$NOTES" ] || { echo "error: missing release notes $NOTES" >&2; exit 1; }

# ---------------------------------------------------------------- release
if api "$API/repos/$OWNER_REPO/releases/tags/$TAG" | jq -e '.id' >/dev/null 2>&1; then
    echo "Release for tag $TAG exists already, syncing its content."
    RELEASE_ID=$(api "$API/repos/$OWNER_REPO/releases/tags/$TAG" | jq -r '.id')
    DRAFT=$(api "$API/repos/$OWNER_REPO/releases/tags/$TAG" | jq -r '.draft')
    if [ "$DRAFT" = "true" ]; then echo "  it is a draft"; else echo "  it is already published"; fi
    PATCH=$(jq -n --arg title "$TITLE" --rawfile body "$NOTES" '{name: $title, body: $body, draft: true}')
    api -X PATCH "$API/repos/$OWNER_REPO/releases/$RELEASE_ID" -d "$PATCH" >/dev/null
    echo "  name and description updated"
else
    # A draft first: if an upload dies half way (this happens on slow uplinks), nobody
    # sees a release whose assets are missing. It is published at the very end.
    echo "Creating release $TAG as a draft ..."
    PAYLOAD=$(jq -n --arg tag "$TAG" --arg title "$TITLE" --rawfile body "$NOTES" \
        '{tag_name: $tag, target_commitish: "main", name: $title, body: $body, draft: true, prerelease: false}')
    RESPONSE=$(api -X POST "$API/repos/$OWNER_REPO/releases" -d "$PAYLOAD")
    RELEASE_ID=$(echo "$RESPONSE" | jq -r '.id')
    if [ "$RELEASE_ID" = "null" ]; then
        echo "error: could not create release:" >&2
        echo "$RESPONSE" | jq -r '.message? // .' >&2
        exit 1
    fi
fi

UPLOAD_URL="https://uploads.github.com/repos/$OWNER_REPO/releases/$RELEASE_ID/assets"

# ---------------------------------------------------------------- assets
for file in "${ASSETS[@]}"; do
    name=$(basename "$file")
    size=$(stat -c%s "$DIST/$file")

    existing=$(api "$API/repos/$OWNER_REPO/releases/$RELEASE_ID/assets" \
        | jq -r --arg n "$name" '.[] | select(.name == $n) | "\(.id) \(.size)"')
    if [ -n "$existing" ]; then
        existing_size=${existing#* }
        if [ "$existing_size" = "$size" ] && [ "${FORCE:-0}" != "1" ]; then
            echo "  $name already uploaded ($size bytes) - skipping (FORCE=1 replaces it)"
            continue
        fi
        echo "  replacing existing asset $name"
        api -X DELETE "$API/repos/$OWNER_REPO/releases/assets/${existing%% *}" >/dev/null
    fi

    echo "  uploading $name ($(( size / 1024 / 1024 )) MB) ..."
    # Slow uplinks drop these transfers; retry, and give up early when the rate collapses
    # instead of hanging for fifteen minutes.
    if ! curl -sS -X POST "$UPLOAD_URL?name=$name" \
        -H "Authorization: Bearer $GITHUB_TOKEN" \
        -H "Accept: application/vnd.github+json" \
        -H "Content-Type: application/octet-stream" \
        --data-binary "@$DIST/$file" \
        --connect-timeout 30 \
        --retry 5 --retry-delay 15 --retry-all-errors \
        --speed-limit 30000 --speed-time 120 \
        -w '\n  uploaded in %{time_total}s (%{speed_upload} B/s)' \
        -o /tmp/gh-upload-response.json; then
        echo "error: upload of $name failed" >&2
        exit 1
    fi
    if ! jq -e '.state == "uploaded"' /tmp/gh-upload-response.json >/dev/null 2>&1; then
        echo "error: upload of $name was rejected:" >&2
        jq -r '.message? // .' /tmp/gh-upload-response.json >&2 || true
        exit 1
    fi
    echo
done

# ---------------------------------------------------------------- publish
echo
echo "Publishing the draft ..."
api -X PATCH "$API/repos/$OWNER_REPO/releases/$RELEASE_ID" -d '{"draft": false}' >/dev/null

echo
echo "Release published: https://github.com/$OWNER_REPO/releases/tag/$TAG"
api "$API/repos/$OWNER_REPO/releases/$RELEASE_ID/assets" \
    | jq -r '.[] | "  \(.name)  \(.size) bytes  \(.browser_download_url)"'

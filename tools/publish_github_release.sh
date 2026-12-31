#!/usr/bin/env bash
# Create a GitHub Release (no GitHub Actions needed) and upload the staged files from releases/.
# Requires a free fine-grained GitHub token with Contents: Read and write on the repo:
#   GH_TOKEN=github_pat_xxx tools/publish_github_release.sh [version] [tag]
# Without a token it prints the manual drag-and-drop steps (works with any GitHub account, no billing).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${1:-1.0.0}"
TAG="${2:-v$VERSION}"
DIR="$ROOT/releases"
REPO="${GITHUB_REPOSITORY:-abbasnaqdi/tiny-asr-android-lib}"
TOKEN="${GH_TOKEN:-${GITHUB_TOKEN:-}}"
shopt -s nullglob
FILES=("$DIR"/tinyasr-* "$DIR/SHA256SUMS")
[ "${#FILES[@]}" -gt 0 ] && [ -f "$DIR/tinyasr-android-$VERSION.aar" ] || {
  echo "No staged release files for $VERSION in $DIR; run tools/stage_release_assets.sh $VERSION first." >&2; exit 1; }

if [ -z "$TOKEN" ]; then
  cat <<TXT
No GH_TOKEN/GITHUB_TOKEN set — nothing uploaded. Two free, Actions-free options:

1) Manual GitHub Release (no token, no payment):
   - Open https://github.com/$REPO/releases/new?tag=$TAG
   - Release title: TinyASR Android $VERSION
   - Drag & drop these files:
$(printf '       %s\n' "${FILES[@]}")
   - Click "Publish release".

2) Fine-grained GitHub token (free):
   - GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens
   - Repository access: only $REPO; Permissions: Contents = Read and write
   - Run: GH_TOKEN=github_pat_xxx tools/publish_github_release.sh $VERSION $TAG
TXT
  exit 0
fi

api="https://api.github.com/repos/$REPO"
auth=(-H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" -H "X-GitHub-Api-Version: 2022-11-28")
# Fail clearly on an invalid/expired token before touching the release.
code=$(curl -sS -o /tmp/release_user.json -w "%{http_code}" "${auth[@]}" "https://api.github.com/user")
if [ "$code" != "200" ]; then
  echo "Token check failed (HTTP $code). Provide a valid free fine-grained token, or leave GH_TOKEN unset for manual web-UI instructions." >&2
  exit 1
fi
# Reuse an existing release for this tag if present, otherwise create it.
code=$(curl -sS -o /tmp/release_get.json -w "%{http_code}" "${auth[@]}" "$api/releases/tags/$TAG")
if [ "$code" = "200" ]; then
  release_id=$(python3 -c "import json;print(json.load(open('/tmp/release_get.json'))['id'])")
  echo "Using existing release for tag $TAG (id=$release_id)"
else
  body=$(printf 'Direct downloads are also committed under `releases/` in the repository.\n\nFiles:\n'; for f in "${FILES[@]}"; do printf -- '- `%s`\n' "$(basename "$f")"; done)
  payload=$(python3 - "$TAG" "$VERSION" "$body" <<'PY'
import json,sys
print(json.dumps({"tag_name":sys.argv[1],"target_commitish":"main","name":"TinyASR Android "+sys.argv[2],"body":sys.argv[3],"draft":False,"prerelease":False}))
PY
)
  code=$(curl -sS -o /tmp/release_post.json -w "%{http_code}" -X POST "${auth[@]}" "$api/releases" -d "$payload")
  [ "$code" = "201" ] || { echo "Release create failed (HTTP $code):" >&2; cat /tmp/release_post.json >&2; exit 1; }
  release_id=$(python3 -c "import json;print(json.load(open('/tmp/release_post.json'))['id'])")
  echo "Created release for tag $TAG (id=$release_id)"
fi
upload="https://uploads.github.com/repos/$REPO/releases/$release_id/assets"
for f in "${FILES[@]}"; do
  name=$(basename "$f")
  code=$(curl -sS -o /tmp/release_asset.json -w "%{http_code}" -X POST \
    "${auth[@]}" -H "Content-Type: application/octet-stream" \
    --data-binary @"$f" "$upload?name=$name")
  if [ "$code" = "201" ]; then echo "uploaded $name"; else echo "upload failed for $name (HTTP $code):" >&2; cat /tmp/release_asset.json >&2; exit 1; fi
done
echo "Release assets uploaded: https://github.com/$REPO/releases/tag/$TAG"

#!/usr/bin/env bash
set -euo pipefail

tag=${1:?Usage: publish-release.sh vX.Y.Z directory source-commit}
directory=$(cd "${2:?Missing signed catalog directory}" && pwd)
commit=${3:?Missing expected source commit}
: "${GH_REPO:?Missing GitHub repository}"
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo 'Expected a vX.Y.Z catalog tag' >&2; exit 1; }
[[ "$commit" =~ ^[a-f0-9]{40}$ ]] || { echo 'Invalid source commit' >&2; exit 1; }
[[ "$(< "$directory/SOURCE_COMMIT")" == "$commit" ]] || { echo 'Artifact source commit mismatch' >&2; exit 1; }
(cd "$directory" && sha256sum --check --strict SHA256SUMS)
status=$(gh api "repos/$GH_REPO/compare/$commit...$tag" --jq '.status')
[[ "$status" == identical ]] || { echo 'Source tag moved since the build' >&2; exit 1; }

# gh stages asset uploads in a draft and publishes only after every upload succeeds.
gh release create "$tag" --verify-tag --target "$commit" --latest --title "$tag" --generate-notes \
  "$directory/index.json" "$directory"/*.ppp "$directory/SHA256SUMS" \
  "$directory/SOURCE_COMMIT" "$directory/SDK.sha256" "$directory/SDK_COMMIT"

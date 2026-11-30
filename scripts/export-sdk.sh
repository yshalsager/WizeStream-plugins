#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
app_dir=${WIZESTREAM_DIR:-$root/build/sdk-source}
read -r expected_commit < "$root/SDK_COMMIT"
[[ "$expected_commit" =~ ^[a-f0-9]{40}$ ]] || { echo 'Invalid SDK_COMMIT' >&2; exit 1; }
[[ "$(git -C "$app_dir" rev-parse HEAD)" == "$expected_commit" ]] || { echo 'SDK source does not match SDK_COMMIT' >&2; exit 1; }
status=$(git -C "$app_dir" status --porcelain --untracked-files=all)
[[ -z "$status" ]] || { echo 'SDK source must be clean' >&2; exit 1; }

export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:ActiveProcessorCount=2"
nice -n 10 "$app_dir/gradlew" -p "$app_dir" --max-workers=2 -DskipFormatKtlint -Pkotlin.compiler.execution.strategy=in-process :app:pluginSdkJar
status=$(git -C "$app_dir" status --porcelain --untracked-files=all)
[[ -z "$status" ]] || { echo 'SDK export changed upstream source' >&2; exit 1; }
mkdir -p "$root/.sdk"
temporary=$(mktemp "$root/.sdk/.plugin-api.XXXXXX")
trap 'rm -f "$temporary"' EXIT
cp "$app_dir/app/build/outputs/plugin-sdk/wizestream-plugin-api.jar" "$temporary"
read -r expected_hash _ < "$root/SDK.sha256"
[[ "$expected_hash" =~ ^[a-f0-9]{64}$ ]] || { echo 'Invalid SDK checksum' >&2; exit 1; }
printf '%s  %s\n' "$expected_hash" "$temporary" | sha256sum --check
mv "$temporary" "$root/.sdk/wizestream-plugin-api.jar"
echo 'Exported and verified the pinned upstream SDK'

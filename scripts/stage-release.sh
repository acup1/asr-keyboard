#!/usr/bin/env bash
# Publish a tag with an APK signed on the maintainer's computer. No private key leaves the host.
set -euo pipefail
cd "$(dirname "$0")/.."
tag=${1:?Expected a tag such as v2.6}
[[ $tag =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || exit 1
[[ $(git branch --show-current) == main && -z $(git status --porcelain) ]] \
    || { echo "Start on a clean main branch" >&2; exit 1; }
git fetch --no-tags origin main
[[ $(git rev-parse HEAD) == "$(git rev-parse origin/main)" ]] \
    || { echo "Sync main with origin first" >&2; exit 1; }
bash scripts/test-words.sh
./gradlew --no-daemon :app:assembleRelease :app:lintRelease
bash scripts/release-apk.sh "$tag"
blob=$(git hash-object -w "app/build/outputs/releases/TinyASR-${tag#v}.apk")
tree=$(printf "100644 blob %s\tapp.apk\n" "$blob" | git mktree)
stage=$(git commit-tree "$tree" -p HEAD -m "Stage locally signed APK for $tag")
git push --atomic origin "$stage:refs/heads/signed/$tag" "HEAD:refs/tags/$tag"
printf 'Staged %s at signed/%s. After verifying the release, remove only this temporary ref with:\n' "$stage" "$tag"
printf 'git push --force-with-lease=refs/heads/signed/%s:%s origin :refs/heads/signed/%s\n' "$tag" "$stage" "$tag"

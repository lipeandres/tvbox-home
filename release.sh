#!/bin/zsh
# Publish a new release: bump version, build, commit, tag, push, GitHub release. Usage: ./release.sh "notes"
set -e
cd "$(dirname "$0")"
[ -z "$(git status --porcelain -- . ':!AndroidManifest.xml')" ] || { echo "Commit or stash other changes first"; exit 1; }
N=$(( $(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' AndroidManifest.xml) + 1 ))
sed -i '' "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$N\"/; s/android:versionName=\"[^\"]*\"/android:versionName=\"$N\"/" AndroidManifest.xml
./build.sh
git add -A && git commit -qm "Release v$N"
git tag "v$N" && git push -q origin HEAD "v$N"
gh release create "v$N" tvbox-home.apk --title "v$N" --notes "${1:-Release v$N}"
echo "Released v$N"

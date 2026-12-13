#!/usr/bin/env bash
# Takes the GmsCore support, Spoof video streams, PoToken provider and Clone app patches from an
# upstream Morphe patches repository, with everything they use, in place of the ones of this repository.
#
#   scripts/sync-upstream.sh [repository URL] [branch, tag or commit]
#
# Defaults: https://github.com/MorpheApp/morphe-patches dev
# Any fork with the layout of Morphe patches works (packages app.morphe.*).
#
# What it does:
#  1. Replaces every file of the patch folders (DIRS) and of scripts/upstream-files.txt with the
#     upstream file. A file upstream deleted is deleted here too.
#  2. Takes the new upstream files that the synced code uses (imports, names of the same package,
#     extension classes named by the patches), repeated until nothing new is needed, and adds
#     them to scripts/upstream-files.txt. New upstream files nothing uses (other patches) are not taken.
#  3. Updates the strings of the patches in English and Vietnamese (the only languages kept here),
#     and adds the strings the synced code uses that this repository lacks.
#  4. Takes the versions of the Morphe patcher libraries.
#  5. Applies again the changes of this repository to the synced files, and keeps the own
#     Constants.kt when upstream changed only its list of app versions.
# Everything is staged. Files this repository changed on purpose (the trimmed settings) are never
# touched; when upstream code needs a change of them, the build fails and nothing is released.
set -euo pipefail

UPSTREAM=${1:-https://github.com/MorpheApp/morphe-patches}
REF=${2:-dev}
cd "$(git rev-parse --show-toplevel)"

K=patches/src/main/kotlin/app/morphe/patches
E=extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared
MANIFEST=scripts/upstream-files.txt
DIRS=(
	$K/shared/misc/gms $K/youtube/misc/gms $K/music/misc/gms
	$K/shared/misc/spoof $K/youtube/misc/spoof $K/music/misc/spoof
	$K/shared/misc/potoken $K/youtube/misc/potoken $K/music/misc/potoken
	$K/shared/misc/fix/proto
	$K/all/misc/clone
	$E/spoof
	extensions/music/src/main/java/app/morphe/extension/music/patches/spoof
	extensions/youtube/src/main/java/app/morphe/extension/youtube/patches/spoof
)
# Resources are only named by strings, so every upstream file of these folders is taken.
RES_DIRS=(patches/src/main/resources/spoof)

echo "Fetching $UPSTREAM $REF"
git fetch -q --depth 1 "$UPSTREAM" "$REF"
UP=$(git rev-parse FETCH_HEAD)

python3 "$(dirname "$0")/sync_upstream.py" "$UP" "$MANIFEST" "${DIRS[@]}" -- "${RES_DIRS[@]}"

# 5. Changes of this repository to the synced files, applied again after every sync.
# The microG settings go to the Advanced screen with the other settings.
sed -i 's/linkHandlingScreen = PreferenceScreen.PRIVACY,/linkHandlingScreen = PreferenceScreen.MISC,/' \
	$K/youtube/misc/gms/GmsCoreSupportPatch.kt $K/music/misc/gms/GmsCoreSupportPatch.kt

# Google Play delivers only the xxhdpi resources, which lack this drawable: the patch finds the
# methods by their string alone.
sed -i '/resourceLiteral(ResourceType.DRAWABLE, "ic_offline_no_content_upside_down"),/d' \
	$K/youtube/misc/gms/Fingerprints.kt

# The Google Photos GmsCore support uses the lists of permissions, actions and authorities.
sed -i 's/^private object Constants {/internal object Constants {/' $K/shared/misc/gms/GmsCoreSupportPatch.kt

# The apps are built from the version Google Play serves and patched with -f (the APK repository goes
# to a lower version when a patch fails), so the list of versions of an app is not used: an upstream
# change of only these lines is not taken, and is no reason to build.
for f in $K/youtube/shared/Constants.kt $K/music/shared/Constants.kt; do
	if git diff --quiet HEAD -- "$f"; then continue; fi
	if ! git diff -U0 HEAD -- "$f" | grep '^[-+]' | grep -v '^\(---\|+++\)' | grep -qv 'version = "'; then
		git checkout -q HEAD -- "$f"
		echo "Only versions changed upstream, not taken: $f"
	fi
done

mapfile -t LISTED < <(grep -v '^#' "$MANIFEST")
git add -A "${DIRS[@]}" "${RES_DIRS[@]}" "$MANIFEST" "${LISTED[@]}" \
	patches/src/main/resources/addresources gradle/libs.versions.toml
git status --short
echo
echo "Upstream: $UPSTREAM @ $UP"

#!/usr/bin/env bash
# Takes upstream (scripts/sync-upstream.sh) and builds the patches, adapting this repository's own
# files only as far as the build needs it. Used by .github/workflows/build.yml; on success the
# result is staged for the commit.
#
#   scripts/build-sync.sh [repository URL] [branch, tag or commit]
#
# Level 1: upstream with its library versions.
#   When the build fails on one of the shared settings files of scripts/upstream-adapt.txt (trimmed
#   here, used by the 3 patches), that file gets upstream's in-place edits between the last sync
#   (scripts/upstream-base) and now, with their imports (scripts/merge3.py edits): renamed calls,
#   changed arguments. No new upstream code is added, and no other file of this repository (the
#   Xessex patches) is ever changed. Up to 3 builds. On success scripts/upstream-base becomes the
#   new upstream commit.
# Level 2: the same upstream files, but the library versions of this repository are kept, and no
#   own file is changed (scripts/upstream-base stays, so the next sync tries level 1 again).
#   Taken when level 1 fails: fixes of the 3 patches still arrive while a library change waits.
# Otherwise the script fails: nothing is committed or released, GitHub emails the owner.
#
# Outputs (in $GITHUB_OUTPUT when set): changed=true|false, level=1|2.
set -uo pipefail

UPSTREAM=${1:-https://github.com/MorpheApp/morphe-patches}
REF=${2:-dev}
cd "$(git rev-parse --show-toplevel)"
GIT_DIR=$(git rev-parse --git-dir)
BASE=$(cat scripts/upstream-base)
OUT=${GITHUB_OUTPUT:-/dev/null}
LOG=$GIT_DIR/build-sync.log

build() {
	chmod +x gradlew
	{ ./gradlew :patches:checkStringResources --no-daemon &&
		./gradlew :patches:buildAndroid -PpatchesName="Xessex" --no-daemon; } 2>&1 | tee "$LOG"
	return "${PIPESTATUS[0]}"
}

reset_tree() {
	git reset -q --hard HEAD
	git clean -fdq
}

# Repository files named in the compiler errors (javac "path:line: error", kotlinc "e: file:///path").
error_files() {
	grep -E '(: error:|^e: )' "$LOG" | grep -oE '(/[^ :]+\.(java|kt))' | sed "s|^file://||;s|^$PWD/||" |
		grep -v '^/' | sort -u
}

# Files of scripts/upstream-adapt.txt among the given ones that upstream had at the last sync and
# has now, changed in between, and not already the upstream file.
adaptable() {
	local f
	for f in "$@"; do
		grep -qxF "$f" scripts/upstream-adapt.txt || continue
		git cat-file -e "$BASE:$f" 2>/dev/null && git cat-file -e "$UP:$f" 2>/dev/null || continue
		[ "$(git rev-parse "$BASE:$f")" != "$(git rev-parse "$UP:$f")" ] &&
			[ "$(git hash-object "$f")" != "$(git rev-parse "$UP:$f")" ] && echo "$f"
	done
}

# merge3 <mode> <file>
merge3() {
	local tmp
	tmp=$(mktemp -d)
	git show "$BASE:$2" > "$tmp/base"
	git show "$UP:$2" > "$tmp/theirs"
	echo "Adapting ($1): $2: $(python3 scripts/merge3.py "$1" "$2" "$tmp/base" "$tmp/theirs")"
	rm -rf "$tmp"
	git add "$2"
}

done_ok() {
	echo "changed=true" >> "$OUT"
	echo "level=$1" >> "$OUT"
	exit 0
}

# Level 1
scripts/sync-upstream.sh "$UPSTREAM" "$REF" || exit 1
UP=$(cat "$GIT_DIR/upstream-head")
if git diff --cached --quiet; then
	echo "No upstream changes."
	echo "changed=false" >> "$OUT"
	exit 0
fi
git fetch -q --depth 1 "$UPSTREAM" "$BASE" || { echo "::warning::Cannot fetch the base $BASE"; BASE=$UP; }

declare -A tried
for attempt in 1 2 3; do
	if build; then
		echo "$UP" > scripts/upstream-base
		git add scripts/upstream-base
		echo "Built at level 1 (attempt $attempt)."
		done_ok 1
	fi
	[ "$attempt" = 3 ] && break
	acted=0
	for f in $(adaptable $(error_files)); do
		[ -n "${tried[$f]:-}" ] && continue
		merge3 edits "$f"
		tried[$f]=1
		acted=1
	done
	[ "$acted" = 1 ] || break
done

# Level 2
echo "::warning::Level 1 failed: building with the library versions of this repository."
reset_tree
KEEP_LIBRARY=1 scripts/sync-upstream.sh "$UPSTREAM" "$REF" || exit 1
if git diff --cached --quiet; then
	echo "::error::Upstream changed only what level 1 could not build."
	exit 1
fi
if build; then
	echo "::warning::Built at level 2: the Morphe library is not updated; this repository's own files need a change."
	done_ok 2
fi
echo "::error::Upstream changes do not build. Nothing is committed or released."
exit 1

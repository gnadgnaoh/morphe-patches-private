#!/usr/bin/env bash
# Takes upstream (scripts/sync-upstream.sh) and builds the patches. Used by
# .github/workflows/build.yml; on success the result is staged for the commit.
#
#   scripts/build-sync.sh [repository URL] [branch, tag or commit]
#
# Only the 3 Morphe patches come from upstream. Of this repository's own files, the shared settings
# files of scripts/upstream-adapt.txt (trimmed copies the 3 patches compile against) are adapted, only
# as far as the build needs it:
#   - scripts/merge3.py edits: upstream's in-place edits since the last sync (scripts/upstream-base),
#     with their imports (renamed calls, changed arguments);
#   - scripts/add_missing.py: the declarations the compiler misses (a new setting of the 3 patches),
#     copied from upstream;
#   - scripts/ai_fix.py, at level 1 only and when the repository has an AI API key (AGENTS.md):
#     an AI model edits those files when the two scripts above find nothing to do; when a Xessex
#     file no longer compiles (an API of the library or of the 3 patches changed), a second AI call
#     adapts that file to the new API, without Morphe code (AGENTS.md, "Xessex files").
# Each attempt builds up to 6 times, adapting between builds while that changes anything.
#
# Levels, the first that builds wins:
#   1. upstream with its Morphe library versions;
#   2. upstream with all its build versions (Kotlin, Android Gradle plugin, Gradle wrapper);
#   3. upstream with the library versions of this repository kept;
#   4. the newest upstream commit since the last sync that builds (level 1 at that commit, binary
#      search, at most 5 commits tried): fixes made upstream before a breaking change still arrive.
# Levels 1, 2 and 4 move scripts/upstream-base to the upstream commit built; level 3 does not
# (the next sync tries again from the same base).
# When nothing newer builds, the upstream commit is written to scripts/upstream-stuck and the run ends
# without release, with a warning; later runs skip that same upstream commit at once, and try again
# as soon as upstream moves on.
#
# Outputs (in $GITHUB_OUTPUT when set): changed=true|false, level=1..4, stuck=true when stuck.
set -uo pipefail

UPSTREAM=${1:-https://github.com/MorpheApp/morphe-patches}
REF=${2:-dev}
cd "$(git rev-parse --show-toplevel)"
GIT_DIR=$(git rev-parse --git-dir)
BASE=$(cat scripts/upstream-base)
OUT=${GITHUB_OUTPUT:-/dev/null}
LOG=$GIT_DIR/build-sync.log
ALLOW=scripts/upstream-adapt.txt

build() {
	chmod +x gradlew
	# With the Gradle daemon: the builds of one run reuse it, and skip most of Gradle's start.
	{ ./gradlew :patches:checkStringResources &&
		./gradlew :patches:buildAndroid -PpatchesName="Xessex"; } > "$LOG" 2>&1
	local rc=$?
	grep -E 'BUILD (SUCCESSFUL|FAILED)|: error:|^e: ' "$LOG" | head -20
	return $rc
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

# Xessex files among the files of the compiler errors: not in the allow list, not synced from
# upstream (scripts/upstream-files.txt and the folders of the 3 patches).
own_files() {
	local f
	for f in $(error_files); do
		[ -f "$f" ] || continue
		grep -qxF "$f" "$ALLOW" scripts/upstream-files.txt && continue
		case "$f" in
		*/gms/* | */spoof/* | */potoken/* | */fix/proto/* | */misc/clone/*) continue ;;
		esac
		echo "$f"
	done
}

# Files of the allow list among the given ones that upstream changed between base and now,
# and that are not already the upstream file.
adaptable() {
	local f
	for f in "$@"; do
		grep -qxF "$f" "$ALLOW" || continue
		git cat-file -e "$BASE:$f" 2>/dev/null && git cat-file -e "$UP:$f" 2>/dev/null || continue
		[ "$(git rev-parse "$BASE:$f")" != "$(git rev-parse "$UP:$f")" ] &&
			[ "$(git hash-object "$f")" != "$(git rev-parse "$UP:$f")" ] && echo "$f"
	done
}

edits() {
	local tmp
	tmp=$(mktemp -d)
	git show "$BASE:$1" > "$tmp/base"
	git show "$UP:$1" > "$tmp/theirs"
	echo "Adapting (upstream edits): $1: $(python3 scripts/merge3.py edits "$1" "$tmp/base" "$tmp/theirs")"
	rm -rf "$tmp"
}

# attempt <ref> [VAR=1 ...]: sync to ref with the given environment, then build and adapt.
# Returns 0 built, 1 failed, 2 nothing changed.
attempt() {
	local ref=$1 f n acted
	shift
	reset_tree
	rm -f "$GIT_DIR/ai-fixed"
	echo "=== Attempt: $ref $*"
	env "$@" scripts/sync-upstream.sh "$UPSTREAM" "$ref" > "$GIT_DIR/sync.log" 2>&1 ||
		{ cat "$GIT_DIR/sync.log"; return 1; }
	UP=$(cat "$GIT_DIR/upstream-head")
	git diff --cached --quiet && return 2
	declare -A tried=()
	local ai_calls=0
	for n in 1 2 3 4 5 6; do
		build && return 0
		[ "$n" = 6 ] && return 1
		acted=0
		# Base-dependent edits only when the base is the last sync (not for level 3).
		# TEST_AI_ONLY=1 (tests only): no script adaptation, the AI fixer alone.
		if [ "${ADAPT_EDITS:-1}" = 1 ] && [ "${TEST_AI_ONLY:-}" != 1 ]; then
			for f in $(adaptable $(error_files)); do
				[ -n "${tried[$f]:-}" ] && continue
				edits "$f"
				tried[$f]=1
				acted=1
			done
		fi
		[ "${TEST_AI_ONLY:-}" = 1 ] || { python3 scripts/add_missing.py "$UP" "$LOG" "$ALLOW" && acted=1; }
		# The AI fixer, when the scripts found nothing to do (at most 3 calls per attempt): the shared
		# settings files first, else the Xessex files that no longer compile.
		if [ "$acted" = 0 ] && [ "${AI_FIX:-0}" = 1 ] && [ "$ai_calls" -lt 3 ]; then
			ai_calls=$((ai_calls + 1))
			python3 scripts/ai_fix.py "$BASE" "$UP" "$LOG" "$ALLOW" && acted=1
			if [ "$acted" = 0 ]; then
				own_files > "$GIT_DIR/ai-own.txt"
				[ -s "$GIT_DIR/ai-own.txt" ] &&
					python3 scripts/ai_fix.py "$BASE" "$UP" "$LOG" "$GIT_DIR/ai-own.txt" own && acted=1
			fi
		fi
		[ "$acted" = 1 ] || return 1
		git add -A $(grep -v '^#' "$ALLOW") extensions patches
	done
}

finish() {
	git add -A
	echo "changed=true" >> "$OUT"
	echo "level=$1" >> "$OUT"
	if [ -s "$GIT_DIR/ai-fixed" ]; then
		echo "ai=true" >> "$OUT"
		echo "::warning::An AI model changed code (review the commit): $(tr '\n' ' ' < "$GIT_DIR/ai-fixed")"
	fi
	echo "Built at level $1, upstream $UP."
	exit 0
}

move_base() {
	echo "$1" > scripts/upstream-base
	rm -f scripts/upstream-stuck
}

# Upstream now.
git fetch -q --depth 1 "$UPSTREAM" "$REF" || exit 1
TARGET=$(git rev-parse FETCH_HEAD)
if [ "$TARGET" = "$(cat scripts/upstream-stuck 2>/dev/null)" ]; then
	echo "::warning::Upstream $TARGET did not build before; waiting for upstream to move on."
	echo "changed=false" >> "$OUT"
	exit 0
fi
git fetch -q --depth 1 "$UPSTREAM" "$BASE" || { echo "::warning::Cannot fetch the base $BASE"; BASE=$TARGET; }

# TEST_LEVEL4=1 (tests only) goes straight to level 4.
if [ "${TEST_LEVEL4:-}" != 1 ]; then
	# Level 1 (the AI fixer, when set up, only here)
	AI_FIX=1 attempt "$TARGET"
	case $? in
		0) move_base "$UP"; finish 1 ;;
		2) echo "No upstream changes."; echo "changed=false" >> "$OUT"; exit 0 ;;
	esac
	# Level 2
	echo "::warning::Level 1 failed; trying the build versions of upstream."
	attempt "$TARGET" ALL_VERSIONS=1 && { move_base "$UP"; finish 2; }
	# Level 3
	echo "::warning::Level 2 failed; trying the library versions of this repository."
	ADAPT_EDITS=0 attempt "$TARGET" KEEP_LIBRARY=1 && finish 3
fi

# Level 4: newest upstream commit since the base that builds.
echo "::warning::Level 3 failed; looking for the newest upstream commit that builds."
since=$(git log -1 --format=%cI "$BASE" 2>/dev/null)
if [ -n "$since" ] && git fetch -q --shallow-since="$since" "$UPSTREAM" "$REF"; then
	mapfile -t commits < <(git rev-list --first-parent "$BASE..$TARGET" 2>/dev/null | tail -n +2)
	# commits: newest first, TARGET excluded (already tried). Binary search for the newest that builds.
	lo=0 hi=${#commits[@]} best="" last="" tries=0
	while [ "$lo" -lt "$hi" ] && [ "$tries" -lt 5 ]; do
		mid=$(((lo + hi) / 2))
		tries=$((tries + 1))
		attempt "${commits[$mid]}"
		rc=$?
		last=${commits[$mid]}:$rc
		if [ "$rc" = 0 ]; then
			best=${commits[$mid]}
			hi=$mid
		elif [ "$rc" = 2 ]; then
			hi=$mid
		else
			lo=$((mid + 1))
		fi
	done
	if [ -n "$best" ]; then
		# The tree holds the last attempt: build the best one again unless that was it.
		[ "$last" = "$best:0" ] || attempt "$best" || best=""
	fi
	if [ -n "$best" ]; then
		move_base "$UP"
		echo "$TARGET" > scripts/upstream-stuck
		finish 4
	fi
fi

echo "::warning::No upstream commit since the last sync builds. Kept the current release; the next run waits for upstream to move on."
reset_tree
echo "$TARGET" > scripts/upstream-stuck
git add scripts/upstream-stuck
echo "changed=stuck" >> "$OUT"
echo "stuck=true" >> "$OUT"
exit 0

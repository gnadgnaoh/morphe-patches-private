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
#     an autonomous tool-using AI agent inspects build/sync logs, local files, scripts, and
#     upstream commits, fixes code or sync scripts, and verifies the build passes. Small fixes to
#     allowed/Xessex/verbatim-upstream files are committed directly (Tier 1); script/build changes
#     are routed to a feature branch and Pull Request (Tier 2).
# Each deterministic attempt builds up to 6 times, adapting between builds while scripts change anything.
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
# Outputs (in $GITHUB_OUTPUT when set): changed=true|false|pr|stuck, level=1..4, stuck=true, ai=true.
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
	grep -E 'BUILD (SUCCESSFUL|FAILED)' "$LOG" | tail -10 || true
	if [ "$rc" -ne 0 ]; then
		grep -E -A 4 '(: error:|^e: )' "$LOG" | head -60 || true
	fi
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
# Returns 0 built, 1 failed, 2 nothing changed, 3 built for Tier 2 PR.
attempt() {
	local ref=$1 f n acted
	shift
	reset_tree
	rm -f "$GIT_DIR/ai-fixed" "$GIT_DIR/ai-mode" "$GIT_DIR/ai-report.md"
	echo "=== Attempt: $ref $*"
	if ! env "$@" scripts/sync-upstream.sh "$UPSTREAM" "$ref" > "$GIT_DIR/sync.log" 2>&1; then
		cat "$GIT_DIR/sync.log"
		if [ "${AI_FIX:-0}" = 1 ] && [ -s "$GIT_DIR/upstream-head" ]; then
			UP=$(cat "$GIT_DIR/upstream-head")
			if python3 scripts/ai_fix.py "$BASE" "$UP" "$GIT_DIR/sync.log" "$ALLOW" \
				--sync-log "$GIT_DIR/sync.log" --upstream-url "$UPSTREAM" --sync-failed; then
				[ "$(cat "$GIT_DIR/ai-mode" 2>/dev/null || echo direct)" = "pr" ] && return 3
				git add -A
				return 0
			fi
		fi
		return 1
	fi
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
		# The autonomous AI agent runs once when deterministic scripts find nothing to do.
		if [ "$acted" = 0 ] && [ "${AI_FIX:-0}" = 1 ] && [ "$ai_calls" -lt 1 ]; then
			ai_calls=$((ai_calls + 1))
			if python3 scripts/ai_fix.py "$BASE" "$UP" "$LOG" "$ALLOW" \
				--sync-log "$GIT_DIR/sync.log" --upstream-url "$UPSTREAM"; then
				[ "$(cat "$GIT_DIR/ai-mode" 2>/dev/null || echo direct)" = "pr" ] && return 3
				git add -A
				return 0
			fi
		fi
		[ "$acted" = 1 ] || return 1
		git add -A $(grep -Ev '^[[:space:]]*(#|$)' "$ALLOW") extensions patches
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

finish_pr() {
	move_base "$UP"
	git add -A
	local branch="ai/fix-${UP:0:7}"
	echo "changed=pr" >> "$OUT"
	echo "level=$1" >> "$OUT"
	echo "ai=true" >> "$OUT"
	echo "ai_branch=$branch" >> "$OUT"
	echo "ai_upstream=${UP:0:7}" >> "$OUT"
	echo "ai_report=$GIT_DIR/ai-report.md" >> "$OUT"
	echo "::warning::AI evolution fix prepared on branch $branch (review PR): $(tr '\n' ' ' < "$GIT_DIR/ai-fixed")"
	echo "Prepared PR fix on branch $branch at level $1, upstream $UP."
	exit 0
}

move_base() {
	echo "$1" > scripts/upstream-base
	rm -f scripts/upstream-stuck
}

# Upstream now.
git fetch -q --depth 1 "$UPSTREAM" "$REF" || exit 1
TARGET=$(git rev-parse FETCH_HEAD)
if [ "${FORCE_AI:-0}" != 1 ] && [ "$TARGET" = "$(cat scripts/upstream-stuck 2>/dev/null)" ]; then
	echo "::warning::Upstream $TARGET did not build before; waiting for upstream to move on."
	echo "changed=false" >> "$OUT"
	exit 0
fi
AI_BRANCH="ai/fix-${TARGET:0:7}"
if [ "${FORCE_AI:-0}" != 1 ] && git ls-remote --heads origin "$AI_BRANCH" 2>/dev/null | grep -q .; then
	echo "::warning::AI fix branch $AI_BRANCH already exists and awaits review."
	echo "changed=false" >> "$OUT"
	exit 0
fi
git fetch -q --depth 1 "$UPSTREAM" "$BASE" || { echo "::warning::Cannot fetch the base $BASE"; BASE=$TARGET; }

# TEST_LEVEL4=1 (tests only) goes straight to level 4.
if [ "${TEST_LEVEL4:-}" != 1 ]; then
	if [ "${TEST_AI_ONLY:-}" = 1 ]; then
		AI_FIX=1 attempt "$TARGET"
		case $? in
			0) move_base "$UP"; finish 1 ;;
			2) echo "No upstream changes."; echo "changed=false" >> "$OUT"; exit 0 ;;
			3) finish_pr 1 ;;
		esac
	else
		# 1. Deterministic Level 1 first (0 AI tokens).
		AI_FIX=0 attempt "$TARGET"
		case $? in
			0) move_base "$UP"; finish 1 ;;
			2) echo "No upstream changes."; echo "changed=false" >> "$OUT"; exit 0 ;;
		esac
		# 2. If upstream changed build/library versions, try deterministic Level 2 before spending AI tokens.
		tried_level2=0
		if ! git diff --quiet "$BASE" "$TARGET" -- gradle/libs.versions.toml build.gradle.kts gradle/wrapper 2>/dev/null; then
			echo "::warning::Level 1 failed and upstream changed build versions; trying deterministic Level 2 before AI."
			tried_level2=1
			attempt "$TARGET" ALL_VERSIONS=1 && { move_base "$UP"; finish 2; }
		fi
		# 3. AI fixer at Level 1.
		AI_FIX=1 attempt "$TARGET"
		case $? in
			0) move_base "$UP"; finish 1 ;;
			2) echo "No upstream changes."; echo "changed=false" >> "$OUT"; exit 0 ;;
			3) finish_pr 1 ;;
		esac
		# 4. Level 2 fallback (if not already tried above).
		if [ "$tried_level2" != 1 ]; then
			echo "::warning::Level 1 failed; trying the build versions of upstream."
			attempt "$TARGET" ALL_VERSIONS=1 && { move_base "$UP"; finish 2; }
		fi
	fi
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

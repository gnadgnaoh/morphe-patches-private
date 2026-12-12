#!/usr/bin/env bash
# Takes the GmsCore support, Spoof video streams and PoToken provider patches from an upstream
# Morphe patches repository, and their translated strings, in place of the ones of this repository.
#
#   scripts/sync-upstream.sh [repository URL] [branch, tag or commit]
#
# Defaults: https://github.com/MorpheApp/morphe-patches dev
# Any fork with the layout of Morphe patches works (packages app.morphe.*).
# Review the changes with git diff, then build: the upstream code can need classes this
# repository dropped, which the build names.
set -euo pipefail

UPSTREAM=${1:-https://github.com/MorpheApp/morphe-patches}
REF=${2:-dev}
cd "$(git rev-parse --show-toplevel)"

K=patches/src/main/kotlin/app/morphe/patches
base=patches/src/main/resources/addresources
E=extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared
DIRS=(
	$K/shared/misc/gms $K/youtube/misc/gms $K/music/misc/gms
	$K/shared/misc/spoof $K/youtube/misc/spoof $K/music/misc/spoof
	$K/shared/misc/potoken $K/youtube/misc/potoken $K/music/misc/potoken
	$K/shared/misc/fix/proto
	$E/spoof
	extensions/music/src/main/java/app/morphe/extension/music/patches/spoof
	extensions/youtube/src/main/java/app/morphe/extension/youtube/patches/spoof
	patches/src/main/resources/spoof
)
# Single files of the patches outside those folders.
mapfile -t FILES < <(git ls-files extensions | grep -iE '(gms|spoof|potoken)[^/]*\.java$' |
	grep -vE "^($(IFS='|'; echo "${DIRS[*]}"))/" || true)

echo "Fetching $UPSTREAM $REF"
git fetch -q --depth 1 "$UPSTREAM" "$REF"
UP=$(git rev-parse FETCH_HEAD)

for d in "${DIRS[@]}"; do
	if git cat-file -e "$UP:$d" 2>/dev/null; then
		# Files upstream removed go too. Files upstream added are only listed, as they are
		# often other patches; take one with git checkout FETCH_HEAD -- <file> if the build needs it.
		git ls-files "$d" | while read -r f; do
			if git cat-file -e "$UP:$f" 2>/dev/null; then git checkout "$UP" -- "$f"; else git rm -q "$f"; fi
		done
		git ls-tree -r --name-only "$UP" -- "$d" | while read -r f; do
			[ -e "$f" ] || echo "New upstream, not taken: $f"
		done
	else
		echo "Not upstream, kept: $d"
	fi
done
for f in "${FILES[@]}"; do
	if git cat-file -e "$UP:$f" 2>/dev/null; then git checkout "$UP" -- "$f"; else echo "Not upstream, kept: $f"; fi
done

# Strings of the patches, in every language.
python3 - "$UP" <<'PY'
import os, re, subprocess, sys
up = sys.argv[1]
base = 'patches/src/main/resources/addresources'
key = re.compile(r'^morphe_(gms|microg|spoof_video_streams|potoken|external_potoken)')
entry = re.compile(r'([ \t]*)<(string|string-array)\s+name="([^"]+)"[^>]*?(?:/>|>.*?</\2>)', re.S)
changed = 0
default_names = set()
for d, _, fs in os.walk(base):
    if os.path.basename(os.path.dirname(os.path.join(d, 'x'))) == 'values' or '/values/' in d + '/':
        for f in fs:
            if f in ('strings.xml', 'arrays.xml'):
                default_names |= {m.group(3) for m in entry.finditer(open(os.path.join(d, f), encoding='utf-8').read())}
for d, _, fs in os.walk(base):
    for f in fs:
        if f not in ('strings.xml', 'arrays.xml'):
            continue
        p = os.path.join(d, f)
        r = subprocess.run(['git', 'show', f'{up}:{p}'], capture_output=True, text=True)
        if r.returncode:
            continue
        theirs = {m.group(3): m.group(0).strip() for m in entry.finditer(r.stdout) if key.match(m.group(3))}
        s = open(p, encoding='utf-8').read()
        ours = {m.group(3) for m in entry.finditer(s)}
        def repl(m):
            n = m.group(3)
            return m.group(1) + theirs[n] if n in theirs else m.group(0)
        s2 = entry.sub(repl, s)
        # A new string is added only where the default strings of this repository have it.
        new = [v for n, v in theirs.items() if n not in ours and n in default_names]
        if new:
            s2 = s2.replace('</resources>', ''.join('    ' + v + '\n' for v in new) + '</resources>')
        if s2 != s:
            open(p, 'w', encoding='utf-8').write(s2)
            changed += 1
print(f'Strings updated in {changed} files')
PY

# Changes of this repository to the synced files, applied again after every sync.
# The microG settings go to the Advanced screen with the other settings.
sed -i 's/linkHandlingScreen = PreferenceScreen.PRIVACY,/linkHandlingScreen = PreferenceScreen.MISC,/' \
	$K/youtube/misc/gms/GmsCoreSupportPatch.kt $K/music/misc/gms/GmsCoreSupportPatch.kt

git add -A "${DIRS[@]}" "${FILES[@]}" "$base" 2>/dev/null || true
git status --short
echo
echo "Upstream: $UPSTREAM @ $UP"
echo "Next: ./gradlew :patches:compileKotlin and push; CI builds the extensions."

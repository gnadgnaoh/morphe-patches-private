"""Three-way merge of a file this repository changed on purpose with a new upstream version.

    merge3.py <full|edits> <ours> <base> <theirs>   (writes the result to <ours>, prints a report)

<base> is the upstream file this repository's file was last synced with, <theirs> the new one.
1. Only in mode "full": git merge-file --ours: upstream edits apply wherever they do not touch what was changed here;
   where they do, this repository's text is kept (trimmed parts stay trimmed).
2. Upstream lines changed in place (one line for one line) are changed here too, when the old line
   is found exactly once: this takes renames of calls and arguments next to trimmed parts.
3. An upstream import whose name the merged file uses is added.
Mode "edits" (steps 2 and 3 only) takes the renames of an API without new upstream code, which may
use what was trimmed here. scripts/build-sync.sh uses only this mode.
"""
import difflib
import re
import subprocess
import sys

mode, ours_p, base_p, theirs_p = sys.argv[1:5]
read = lambda p: open(p, encoding='utf-8').read()
base, theirs = read(base_p).splitlines(True), read(theirs_p).splitlines(True)

if mode == 'full':
    merged = subprocess.run(['git', 'merge-file', '--ours', '-p', ours_p, base_p, theirs_p],
                            capture_output=True, text=True).stdout
else:
    merged = read(ours_p)
m = merged.splitlines(True)

replaced = 0
for tag, i1, i2, j1, j2 in difflib.SequenceMatcher(None, base, theirs, autojunk=False).get_opcodes():
    if tag != 'replace' or i2 - i1 != j2 - j1:
        continue
    for old, new in zip(base[i1:i2], theirs[j1:j2]):
        if old == new or not old.strip() or new in m:
            continue
        at = [k for k, line in enumerate(m) if line == old]
        if len(at) == 1:
            m[at[0]] = new
            replaced += 1

IMPORT = re.compile(r'^import\s+(?:static\s+)?([\w.]+?)(?:\.\*)?\s*;?\s*$')
body = ''.join(line for line in m if not IMPORT.match(line))
last_import = max((k for k, line in enumerate(m) if IMPORT.match(line)), default=None)
added = 0
for line in theirs:
    mo = IMPORT.match(line)
    if not mo or line in m or last_import is None:
        continue
    if re.search(r'\b%s\b' % re.escape(mo.group(1).rsplit('.', 1)[-1]), body):
        last_import += 1
        m.insert(last_import, line)
        added += 1

open(ours_p, 'w', encoding='utf-8').write(''.join(m))
print(f'{replaced} lines changed in place, {added} imports added')

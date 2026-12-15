"""Copies from upstream the declarations a build misses in the shared settings files.

    add_missing.py <upstream commit> <build log> <allow list>

When upstream code of the 3 patches uses a setting, method or constant that the trimmed copy of a
shared settings file (listed in <allow list>) does not have, javac reports "cannot find symbol"
and kotlinc "Unresolved reference". The declaration of that name is taken from the upstream version
of a listed file that has it and the local one lacks, and put after the same neighbour line as
upstream (or before the last closing brace), with the upstream imports it uses. A missing class that
upstream has as its own extension file this repository lacks is taken whole. Nothing else is
changed: no file of the Xessex patches, no other upstream code.
Prints one line per copied declaration; exit 0 when anything was copied, 1 when nothing.
"""
import os
import re
import subprocess
import sys

up, log_path, allow_path = sys.argv[1:4]
allowed = [l.strip() for l in open(allow_path) if l.strip() and not l.startswith('#')]
log = open(log_path, encoding='utf-8', errors='ignore').read()

# Missing names.
names = set()
for m in re.finditer(r'error: cannot find symbol\n(?:.*\n){0,3}?\s*symbol:\s+(?:static |variable |method |class )?(\w+)', log):
    names.add(m.group(1))
for m in re.finditer(r"^e: .*Unresolved reference:? '?(\w+)'?", log, re.M):
    names.add(m.group(1))
# javac "cannot find symbol" on a static import puts the name in the import line.
for m in re.finditer(r'error: cannot find symbol\n\s*import static [\w.]+\.(\w+);', log):
    names.add(m.group(1))


def upstream(p):
    r = subprocess.run(['git', 'show', f'{up}:{p}'], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else None


def declaration(lines, name, kotlin):
    """Start and end (exclusive) of the member declaring name, by balanced brackets."""
    if kotlin:
        start_re = re.compile(r'^\s*(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:private|internal|public|protected|const|'
                              r'override|inline|lateinit|open|data|enum|sealed)\s+)*'
                              r'(?:val|var|fun|object|class)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?' + re.escape(name) + r'\b')
    else:
        start_re = re.compile(r'^\s*(?:(?:public|protected|private|static|final|abstract|synchronized|'
                              r'volatile|transient|default)\s+)+[\w<>\[\], ?.]+\s+' + re.escape(name) + r'\s*[=(;{]')
    for i, line in enumerate(lines):
        if not start_re.match(line):
            continue
        # Annotations and doc comment just above belong to it.
        s = i
        while s > 0 and (lines[s - 1].strip().startswith(('@', '*', '/**', '*/')) and lines[s - 1].strip()):
            s -= 1
        depth, j = 0, i
        while j < len(lines):
            code = re.sub(r'"(?:\\.|[^"\\])*"|//.*', '', lines[j])
            depth += code.count('(') + code.count('{') + code.count('[') \
                - code.count(')') - code.count('}') - code.count(']')
            stripped = code.strip()
            j += 1
            if depth <= 0 and (kotlin and not stripped.endswith(('=', ',', '(', '.', '->', '+', '&&', '||'))
                               and not (j < len(lines) and lines[j].strip().startswith(('.', '?.', '+', '&&', '||')))
                               or not kotlin and (stripped.endswith((';', '}')))):
                return s, j
        return None
    return None


IMPORT = re.compile(r'^import\s+(?:static\s+)?([\w.]+?)(?:\.\*)?\s*;?\s*$')
changed = False

# A missing class that upstream has as a file of its own and this repository lacks (for example the
# enum of a new setting): the whole upstream file is taken, nothing else.
up_files = subprocess.run(['git', 'ls-tree', '-r', '--name-only', up], capture_output=True, text=True).stdout.split()
by_name = {}
for f in up_files:
    if f.endswith(('.java', '.kt')) and f.startswith('extensions/') and '/src/main/' in f:
        by_name.setdefault(f.rsplit('/', 1)[1].rsplit('.', 1)[0], []).append(f)
for name in sorted(names):
    cands = [f for f in by_name.get(name, []) if not os.path.exists(f)]
    if len(cands) == 1:
        os.makedirs(os.path.dirname(cands[0]), exist_ok=True)
        open(cands[0], 'w', encoding='utf-8').write(upstream(cands[0]))
        print(f'Taken from upstream: {cands[0]}')
        changed = True

for name in sorted(names):
    for p in allowed:
        theirs = upstream(p)
        if theirs is None:
            continue
        try:
            ours = open(p, encoding='utf-8').read()
        except FileNotFoundError:
            continue
        kotlin = p.endswith('.kt')
        t, o = theirs.splitlines(True), ours.splitlines(True)
        span = declaration(t, name, kotlin)
        if not span or declaration(o, name, kotlin):
            continue
        block = t[span[0]:span[1]]
        # Place after the nearest upstream line above it that this file has, else before the last brace.
        at = None
        for k in range(span[0] - 1, -1, -1):
            if t[k].strip() and t[k] in o and not IMPORT.match(t[k]):
                idx = [n for n, l in enumerate(o) if l == t[k]]
                if len(idx) == 1:
                    # Do not split a declaration: move past it.
                    at = idx[0] + 1
                    while at < len(o) and o[at].strip() and o[at].startswith((' ' * 8, '\t\t')):
                        at += 1
                    break
        if at is None:
            at = max(n for n, l in enumerate(o) if l.strip() == '}')
        o[at:at] = block
        # Imports the declaration needs.
        body = ''.join(block)
        last_import = max((n for n, l in enumerate(o) if IMPORT.match(l)), default=None)
        if last_import is not None:
            for line in t:
                mo = IMPORT.match(line)
                if mo and line not in o and re.search(r'\b%s\b' % re.escape(mo.group(1).rsplit('.', 1)[-1]), body):
                    last_import += 1
                    o.insert(last_import, line)
        open(p, 'w', encoding='utf-8').write(''.join(o))
        print(f'Copied from upstream: {name} into {p} ({len(block)} lines)')
        changed = True
        break
sys.exit(0 if changed else 1)

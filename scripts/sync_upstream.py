"""Steps 1-4 of sync-upstream.sh. Arguments: <upstream commit> <manifest> <dirs...> -- <resource dirs...>"""
import os
import re
import subprocess
import sys

up, manifest = sys.argv[1], sys.argv[2]
rest = sys.argv[3:]
cut = rest.index('--')
dirs, res_dirs = rest[:cut], rest[cut + 1:]


def git(*a):
    return subprocess.run(['git', *a], capture_output=True, text=True, check=True).stdout


up_files = set(git('ls-tree', '-r', '--name-only', up).split('\n')) - {''}
_cache = {}


def up_text(p):
    if p not in _cache:
        _cache[p] = git('show', f'{up}:{p}')
    return _cache[p]


def take(p):
    os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
    data = subprocess.run(['git', 'show', f'{up}:{p}'], capture_output=True, check=True).stdout
    with open(p, 'wb') as f:
        f.write(data)


def in_dirs(p, ds):
    return any(p.startswith(d.rstrip('/') + '/') for d in ds)


lines = open(manifest).read().splitlines()
header = [l for l in lines if l.startswith('#')]
listed = [l.strip() for l in lines if l.strip() and not l.startswith('#')]
local = set(git('ls-files').split('\n')) - {''}

# 1. Replace or delete the synced files.
synced = set()
for p in sorted({f for f in local if in_dirs(f, dirs + res_dirs)} | set(listed)):
    if p in up_files:
        take(p)
        synced.add(p)
    elif os.path.exists(p):
        git('rm', '-q', p)
        print(f'Deleted, as upstream did: {p}')
for p in sorted(f for f in up_files if in_dirs(f, res_dirs)):
    if not os.path.exists(p):
        take(p)
        print(f'New upstream resource: {p}')

# 2. New upstream files the synced code uses.
KT_ROOT = 'patches/src/main/kotlin/'
JAVA_MARK = '/src/main/java/'
up_by_dir = {}
up_java = {}
for f in up_files:
    if f.endswith(('.kt', '.java')):
        up_by_dir.setdefault(os.path.dirname(f), []).append(f)
    if f.endswith('.java') and JAVA_MARK in f:
        up_java[f.split(JAVA_MARK, 1)[1][:-5].replace('/', '.')] = f

IDENT = re.compile(r'\b[A-Za-z_]\w*\b')
# Top level declarations that other files can use (not private).
DECL = re.compile(r'^(?:(?:internal|public|const|inline|data|sealed|enum|abstract|open|annotation)\s+)*'
                  r'(?:val|var|fun|object|class|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)', re.M)
_decls = {}


def kt_decls(p):
    if p not in _decls:
        _decls[p] = set(DECL.findall(up_text(p)))
    return _decls[p]


def needed_by(p):
    t = open(p, encoding='utf-8', errors='ignore').read()
    body = re.sub(r'^\s*(?:package|import)\s.*$', '', t, flags=re.M)
    idents = set(IDENT.findall(body))
    found = set()
    for fqn in re.findall(r'^\s*import\s+(?:static\s+)?([\w.]+)', t, flags=re.M):
        if not fqn.startswith('app.morphe.'):
            continue
        parts = fqn.split('.')
        for i in range(len(parts), 0, -1):
            cls = '.'.join(parts[:i])
            if cls in up_java:
                found.add(up_java[cls])
                break
        for c in up_by_dir.get(KT_ROOT + '/'.join(parts[:-1]), []):
            if c.endswith('.kt') and parts[-1] in kt_decls(c):
                found.add(c)
    for c in up_by_dir.get(os.path.dirname(p), []):
        if os.path.exists(c):
            continue
        if c.endswith('.java'):
            if os.path.basename(c)[:-5] in idents:
                found.add(c)
        elif kt_decls(c) & idents:
            found.add(c)
    for m in re.findall(r'Lapp/morphe/extension/([\w/$]+);', t):
        fqn = 'app.morphe.extension.' + m.split('$')[0].replace('/', '.')
        if fqn in up_java:
            found.add(up_java[fqn])
    return {f for f in found if not os.path.exists(f)}


added = []
todo = sorted(synced)
while todo:
    p = todo.pop()
    if not p.endswith(('.kt', '.java')) or not os.path.exists(p):
        continue
    for n in sorted(needed_by(p)):
        take(n)
        synced.add(n)
        added.append(n)
        todo.append(n)
        print(f'New upstream file the patches use: {n}')

for f in sorted(up_files):
    if in_dirs(f, dirs) and not os.path.exists(f):
        print(f'New upstream, not used, not taken: {f}')

keep = sorted(p for p in set(listed) | set(added) if os.path.exists(p) and not in_dirs(p, dirs + res_dirs))
with open(manifest, 'w') as f:
    f.write('\n'.join(header + keep) + '\n')

# 3. Strings.
base = 'patches/src/main/resources/addresources'
entry = re.compile(r'([ \t]*)<(string|string-array)\s+name="([^"]+)"[^>]*?(?:/>|>.*?</\2>)', re.S)
prefix = re.compile(r'^morphe_(gms|microg|spoof_video_streams|potoken|external_potoken|clone)')
used = set()
for p in synced:
    if p.endswith(('.kt', '.java')) and os.path.exists(p):
        used |= set(re.findall(r'"(morphe_[a-z0-9_]+)', open(p, encoding='utf-8', errors='ignore').read()))
default_names = set()
for app in os.listdir(os.path.join(base, 'values')):
    for f in ('strings.xml', 'arrays.xml'):
        p = os.path.join(base, 'values', app, f)
        if os.path.exists(p):
            default_names |= {m.group(3) for m in entry.finditer(open(p, encoding='utf-8').read())}
wanted_new = used - default_names
changed = 0
for d, _, fs in os.walk(base):
    for f in fs:
        p = os.path.join(d, f)
        if f not in ('strings.xml', 'arrays.xml') or p not in up_files:
            continue
        theirs = {m.group(3): m.group(0).strip() for m in entry.finditer(up_text(p))
                  if prefix.match(m.group(3)) or m.group(3) in wanted_new}
        s = open(p, encoding='utf-8').read()
        ours = {m.group(3) for m in entry.finditer(s)}
        s2 = entry.sub(lambda m: m.group(1) + theirs[m.group(3)] if m.group(3) in theirs else m.group(0), s)
        new = [v for n, v in theirs.items() if n not in ours and (n in default_names or n in wanted_new)]
        if new:
            s2 = s2.replace('</resources>', ''.join('    ' + v + '\n' for v in new) + '</resources>')
        if s2 != s:
            open(p, 'w', encoding='utf-8').write(s2)
            changed += 1
print(f'Strings updated in {changed} files')

# 4. Versions of the Morphe patcher libraries.
toml = 'gradle/libs.versions.toml'
if os.environ.get('ALL_VERSIONS') == '1':
    # Build tools too (Kotlin, Android Gradle plugin, Gradle): the whole version catalog and wrapper.
    for p in (toml, 'gradle/wrapper/gradle-wrapper.properties', 'gradle/wrapper/gradle-wrapper.jar', 'build.gradle.kts'):
        if p in up_files:
            take(p)
    print('All build versions taken from upstream (ALL_VERSIONS=1)')
elif os.environ.get('KEEP_LIBRARY') == '1':
    print('Morphe library versions kept (KEEP_LIBRARY=1)')
elif toml in up_files:
    theirs = dict(re.findall(r'^(morphe-[\w-]+)\s*=\s*"([^"]+)"', up_text(toml), flags=re.M))
    s = open(toml).read()
    s2 = re.sub(r'^(morphe-[\w-]+)(\s*=\s*)"([^"]+)"',
                lambda m: f'{m.group(1)}{m.group(2)}"{theirs.get(m.group(1), m.group(3))}"', s, flags=re.M)
    if s2 != s:
        open(toml, 'w').write(s2)
        print('Morphe library versions updated')

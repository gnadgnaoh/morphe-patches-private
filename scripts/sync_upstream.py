"""Steps 1-4 of sync-upstream.sh. Arguments: <upstream commit> <manifest> <dirs...> -- <resource dirs...>"""
import os
import re
import subprocess
import sys

KT_ROOT = 'patches/src/main/kotlin/'
JAVA_MARK = '/src/main/java/'
PROTO_MARK = '/src/main/proto/'

IDENT = re.compile(r'\b[A-Za-z_]\w*\b')
# Top level declarations that other files can use (not private).
DECL = re.compile(r'^(?:(?:internal|public|const|inline|data|sealed|enum|abstract|open|annotation)\s+)*'
                  r'(?:val|var|fun|object|class|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)', re.M)
PROTO_TOP_DECL = re.compile(r'^(?:message|enum|service)\s+(\w+)\b', re.M)
PROTO_IMPORT = re.compile(r'^\s*import\s+(?:public\s+)?\"([^\"]+\.proto)\"\s*;', re.M)


def proto_outer_names(text, filename):
    """Return (java_pkg, outer_names, multiple_files_top_decls) for a .proto file per protoc rules."""
    m_pkg = re.search(r'^\s*option\s+java_package\s*=\s*"([^"]+)"\s*;', text, re.M)
    if not m_pkg:
        m_pkg = re.search(r'^\s*package\s+([\w.]+)\s*;', text, re.M)
    if not m_pkg:
        return None, [], []
    java_pkg = m_pkg.group(1)
    top_decls = PROTO_TOP_DECL.findall(text)
    m_outer = re.search(r'^\s*option\s+java_outer_classname\s*=\s*"([^"]+)"\s*;', text, re.M)
    if m_outer:
        outer_names = [m_outer.group(1)]
    else:
        stem = os.path.basename(filename)
        if stem.endswith('.proto'):
            stem = stem[:-6]
        pascal = ''.join(w[:1].upper() + w[1:] for w in re.split(r'[^A-Za-z0-9]+', stem) if w)
        if not pascal:
            outer_names = []
        elif pascal in top_decls:
            outer_names = [pascal + 'OuterClass']
        else:
            outer_names = [pascal, pascal + 'OuterClass']
    multiple = bool(re.search(r'^\s*option\s+java_multiple_files\s*=\s*true\b', text, re.M))
    return java_pkg, outer_names, (top_decls if multiple else [])


def build_proto_index(up_files, text_loader):
    """Build (up_proto_fqn_map, up_proto_by_rel_map) for all upstream .proto files."""
    up_proto = {}
    up_proto_by_rel = {}
    for f in sorted(up_files):
        if not (f.endswith('.proto') and PROTO_MARK in f):
            continue
        rel = f.split(PROTO_MARK, 1)[1]
        up_proto_by_rel.setdefault(rel, f)
        java_pkg, outer_names, multi_decls = proto_outer_names(text_loader(f), f)
        if not java_pkg:
            continue
        for idx, outer in enumerate(outer_names):
            fqn = f'{java_pkg}.{outer}'
            if idx == 0:
                up_proto[fqn] = f
            else:
                up_proto.setdefault(fqn, f)
        for decl in multi_decls:
            up_proto.setdefault(f'{java_pkg}.{decl}', f)
    return up_proto, up_proto_by_rel


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    up, manifest = argv[0], argv[1]
    rest = argv[2:]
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

    adapt_set = set()
    if os.path.exists('scripts/upstream-adapt.txt'):
        adapt_set = {
            l.strip() for l in open('scripts/upstream-adapt.txt', encoding='utf-8')
            if l.strip() and not l.startswith('#')
        }

    lines = open(manifest, encoding='utf-8').read().splitlines()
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

    # 2. New upstream files (and .proto dependencies) the synced code uses.
    up_by_dir = {}
    up_java = {}
    for f in up_files:
        if f.endswith(('.kt', '.java')):
            up_by_dir.setdefault(os.path.dirname(f), []).append(f)
        if f.endswith('.java') and JAVA_MARK in f:
            up_java[f.split(JAVA_MARK, 1)[1][:-5].replace('/', '.')] = f

    up_proto, up_proto_by_rel = build_proto_index(up_files, up_text)
    _decls = {}

    def kt_decls(p):
        if p not in _decls:
            _decls[p] = set(DECL.findall(up_text(p)))
        return _decls[p]

    def needed_by(p):
        t = open(p, encoding='utf-8', errors='ignore').read()
        if p.endswith('.proto'):
            found_proto = set()
            for rel in PROTO_IMPORT.findall(t):
                if rel in up_proto_by_rel:
                    found_proto.add(up_proto_by_rel[rel])
            return {f for f in found_proto if f not in synced and f not in adapt_set}

        m_pkg = re.search(r'^\s*package\s+([\w.]+)\s*;?', t, re.M)
        pkg = m_pkg.group(1) if m_pkg else None
        body = re.sub(r'^\s*(?:package|import)\s.*$', '', t, flags=re.M)
        idents = set(IDENT.findall(body))
        found_code = set()
        found_proto = set()
        for fqn in re.findall(r'^\s*import\s+(?:static\s+)?([\w.]+)', t, flags=re.M):
            if not fqn.startswith('app.morphe.'):
                continue
            parts = fqn.split('.')
            for i in range(len(parts), 0, -1):
                cls = '.'.join(parts[:i])
                if cls in up_java:
                    found_code.add(up_java[cls])
                    break
                if cls in up_proto:
                    found_proto.add(up_proto[cls])
                    break
            for c in up_by_dir.get(KT_ROOT + '/'.join(parts[:-1]), []):
                if c.endswith('.kt') and parts[-1] in kt_decls(c):
                    found_code.add(c)
        if pkg:
            prefix = pkg + '.'
            for cls, pf in up_proto.items():
                if cls.startswith(prefix) and '.' not in cls[len(prefix):]:
                    if cls[len(prefix):] in idents:
                        found_proto.add(pf)
        for c in up_by_dir.get(os.path.dirname(p), []):
            if os.path.exists(c):
                continue
            if c.endswith('.java'):
                if os.path.basename(c)[:-5] in idents:
                    found_code.add(c)
            elif kt_decls(c) & idents:
                found_code.add(c)
        for m in re.findall(r'Lapp/morphe/extension/([\w/$]+);', t):
            fqn = 'app.morphe.extension.' + m.split('$')[0].replace('/', '.')
            if fqn in up_java:
                found_code.add(up_java[fqn])
        return (
            {f for f in found_code if not os.path.exists(f) and f not in adapt_set}
            | {f for f in found_proto if f not in synced and f not in adapt_set}
        )

    added = []
    todo = sorted(synced)
    while todo:
        p = todo.pop()
        if not p.endswith(('.kt', '.java', '.proto')) or not os.path.exists(p):
            continue
        for n in sorted(needed_by(p)):
            existed = os.path.exists(n)
            take(n)
            synced.add(n)
            added.append(n)
            todo.append(n)
            label = 'Updated upstream proto dependency' if existed else 'New upstream file the patches use'
            print(f'{label}: {n}')

    for f in sorted(up_files):
        if in_dirs(f, dirs) and not os.path.exists(f):
            print(f'New upstream, not used, not taken: {f}')

    keep = sorted(p for p in set(listed) | set(added) if os.path.exists(p) and not in_dirs(p, dirs + res_dirs))
    with open(manifest, 'w', encoding='utf-8') as f:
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
        s = open(toml, encoding='utf-8').read()
        s2 = re.sub(r'^(morphe-[\w-]+)(\s*=\s*)"([^"]+)"',
                    lambda m: f'{m.group(1)}{m.group(2)}"{theirs.get(m.group(1), m.group(3))}"', s, flags=re.M)
        if s2 != s:
            open(toml, 'w', encoding='utf-8').write(s2)
            print('Morphe library versions updated')


if __name__ == '__main__':
    main()


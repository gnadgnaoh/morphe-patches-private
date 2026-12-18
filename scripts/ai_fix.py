"""Autonomous CI fixer & self-evolution agent for scripts/build-sync.sh.

    ai_fix.py <upstream_base> <upstream_now> <build_log> <allow_list>
              [--sync-log <path>] [--upstream-url <url>] [--sync-failed]

Runs a bounded multi-turn tool-calling agent (ReAct JSON loop over OpenAI-compatible
chat completions) with read/search/upstream/CI tools, controlled file editing, and
local sync/build verification.

Safety & Tiers:
- Protected files (.github/workflows/*, scripts/ai_fix.py, AGENTS.md, etc.) can never be modified.
- Xessex patches cannot be deleted, emptied, or stripped of patch declarations.
- A full build (:patches:checkStringResources + :patches:buildAndroid) must pass on the exact
  final tree before exit 0 (unless AI_SKIP_FINAL_BUILD=1 in unit tests).
- Tier 1 ("direct"): small fixes strictly within allow_list / Xessex files / verbatim upstream
  files (+ scripts/upstream-files.txt) -> written to .git/ai-mode = "direct".
- Tier 2 ("pr"): edits to sync scripts, build configs, synced patches, or larger fixes ->
  written to .git/ai-mode = "pr" with .git/ai-report.md so CI opens a PR instead of pushing main.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.request

PROTECTED_EXACT = {
    'scripts/ai_fix.py',
    'scripts/test_sync_and_ai.py',
    'AGENTS.md',
    'GEMINI.md',
    '.github/copilot-instructions.md',
    'patches/build.gradle.kts',
    'patches/src/main/kotlin/app/morphe/patches/util/resource/CheckStringResources.kt',
}
PROTECTED_PREFIXES = (
    '.github/workflows/',
    '.git/',
)

SYNC_DIRS = (
    'patches/src/main/kotlin/app/morphe/patches/shared/misc/gms/',
    'patches/src/main/kotlin/app/morphe/patches/youtube/misc/gms/',
    'patches/src/main/kotlin/app/morphe/patches/music/misc/gms/',
    'patches/src/main/kotlin/app/morphe/patches/shared/misc/spoof/',
    'patches/src/main/kotlin/app/morphe/patches/youtube/misc/spoof/',
    'patches/src/main/kotlin/app/morphe/patches/music/misc/spoof/',
    'patches/src/main/kotlin/app/morphe/patches/shared/misc/potoken/',
    'patches/src/main/kotlin/app/morphe/patches/youtube/misc/potoken/',
    'patches/src/main/kotlin/app/morphe/patches/music/misc/potoken/',
    'patches/src/main/kotlin/app/morphe/patches/shared/misc/fix/proto/',
    'patches/src/main/kotlin/app/morphe/patches/all/misc/clone/',
    'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof/',
    'extensions/music/src/main/java/app/morphe/extension/music/patches/spoof/',
    'extensions/youtube/src/main/java/app/morphe/extension/youtube/patches/spoof/',
    'patches/src/main/resources/spoof/',
)

XESSEX_MARKERS = (
    '/googlephotos/',
    '/xsb/',
    '/xessex/',
    '/sponsorblock/',
    '/ad/',
    '/ads/',
    '/backgroundplayback/',
    '/miniplayer/',
    '/audio/',
    '/exclusiveaudio/',
    '/premium/',
    '/hidepremium/',
    '/privacy/',
)
XESSEX_EXACT = {
    'extensions/music/src/main/java/app/morphe/extension/music/patches/HidePremiumPromotionsPatch.java',
    'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/patches/SanitizeSharingLinksPatch.java',
    'patches/src/main/kotlin/app/morphe/patches/youtube/shared/Constants.kt',
    'patches/src/main/kotlin/app/morphe/patches/music/shared/Constants.kt',
    'patches/src/main/kotlin/app/morphe/patches/youtube/shared/Fingerprints.kt',
    'patches/src/main/kotlin/app/morphe/patches/music/shared/Fingerprints.kt',
    'patches/src/main/kotlin/app/morphe/patches/shared/Fingerprints.kt',
}
NEVER_OVERWRITE_UPSTREAM = {
    'patches/src/main/kotlin/app/morphe/patches/youtube/shared/Constants.kt',
    'patches/src/main/kotlin/app/morphe/patches/music/shared/Constants.kt',
    'scripts/upstream-adapt.txt',
}

PATCH_DECL_RE = re.compile(r'\b(?:patch|bytecodePatch|resourcePatch|rawResourcePatch)\s*\(')


def run_cmd(cmd, env=None, timeout=120):
    return subprocess.run(cmd, capture_output=True, text=True, env=env, timeout=timeout)


def git_show(ref, path):
    r = subprocess.run(['git', 'show', f'{ref}:{path}'], capture_output=True)
    return r.stdout if r.returncode == 0 else None


def git_show_text(ref, path):
    data = git_show(ref, path)
    return data.decode('utf-8', errors='replace') if data is not None else None


def resolve_repo_path(raw_path):
    if not isinstance(raw_path, str) or not raw_path.strip():
        return None
    norm = os.path.normpath(raw_path.strip().replace('\\', '/')).replace('\\', '/')
    if norm.startswith('/') or norm == '.' or norm == '..' or norm.startswith('../'):
        return None
    if norm == '.git' or norm.startswith('.git/'):
        return None
    return norm


def is_protected(path):
    if path in PROTECTED_EXACT:
        return True
    return any(path.startswith(pref) for pref in PROTECTED_PREFIXES)


def is_xessex_path(path, adapt_set=None):
    if adapt_set and path in adapt_set:
        return False
    if path in XESSEX_EXACT:
        return True
    if any(marker in path for marker in XESSEX_MARKERS):
        return True
    return False


def is_sync_dir_path(path):
    return any(path.startswith(d) for d in SYNC_DIRS)


def extract_errors(log_text, max_chars=12000):
    lines = log_text.splitlines()
    cwd = os.getcwd().rstrip('/') + '/'
    picked = []
    i = 0
    while i < len(lines):
        line = lines[i].replace(cwd, '')
        if re.search(r'(: error:|^e: |\bFAILURE:\b|Execution failed for task)', line):
            end = min(len(lines), i + 6)
            for j in range(i, end):
                l2 = lines[j].replace(cwd, '')
                if j > i and re.search(r'(: error:|^e: )', l2):
                    break
                picked.append(l2)
                if j > i and not re.match(r'^(\s+(symbol|location|required|found|reason|where):|\s*\^|\s*$|> )', l2):
                    if j >= i + 3:
                        break
            i = j if (j > i and re.search(r'(: error:|^e: )', lines[j].replace(cwd, ''))) else (j + 1)
            continue
        i += 1
    out = '\n'.join(picked).strip()
    tail = '\n'.join(l.replace(cwd, '') for l in lines[-60:])
    if not out:
        return tail[-max_chars:]
    combined = out
    if 'FAILURE:' not in combined and 'FAILURE:' in tail:
        combined = combined + '\n\n--- Gradle tail ---\n' + tail
    return combined[:max_chars]


def extract_json_object(text):
    if not isinstance(text, str):
        return None
    s = text.strip()
    # Strip markdown code fences if present.
    fence = re.search(r'```(?:json)?\s*(.*?)```', s, re.S | re.I)
    if fence:
        candidate = fence.group(1).strip()
        try:
            obj = json.loads(candidate)
            if isinstance(obj, dict):
                return obj
        except json.JSONDecodeError:
            s = candidate
    # Direct parse first.
    try:
        obj = json.loads(s)
        if isinstance(obj, dict):
            return obj
    except json.JSONDecodeError:
        pass
    # Scan for the first balanced JSON object respecting string escapes.
    start = -1
    depth = 0
    in_str = False
    escape = False
    for idx, ch in enumerate(s):
        if start == -1:
            if ch == '{':
                start = idx
                depth = 1
                in_str = False
                escape = False
            continue
        if in_str:
            if escape:
                escape = False
            elif ch == '\\':
                escape = True
            elif ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch == '{':
                depth += 1
            elif ch == '}':
                depth -= 1
                if depth == 0:
                    try:
                        obj = json.loads(s[start:idx + 1])
                        if isinstance(obj, dict):
                            return obj
                    except json.JSONDecodeError:
                        start = -1
    return None


def snapshot_tree():
    with tempfile.TemporaryDirectory() as tmp:
        idx = os.path.join(tmp, 'index')  # Must not exist beforehand.
        env = os.environ.copy()
        env['GIT_INDEX_FILE'] = idx
        subprocess.run(['git', 'add', '-A'], env=env, check=True, capture_output=True)
        return subprocess.run(['git', 'write-tree'], env=env, check=True, capture_output=True, text=True).stdout.strip()


def diff_trees(t1, t2):
    r = subprocess.run(['git', 'diff', '--name-status', '--no-renames', t1, t2],
                       capture_output=True, text=True, check=True)
    changes = []
    for line in r.stdout.splitlines():
        if not line.strip():
            continue
        parts = line.split('\t', 1)
        if len(parts) == 2:
            changes.append((parts[0].strip(), parts[1].strip()))
    return changes


def diff_numstat(t1, t2):
    r = subprocess.run(['git', 'diff', '--numstat', '--no-renames', t1, t2],
                       capture_output=True, text=True, check=True)
    stats = {}
    for line in r.stdout.splitlines():
        parts = line.split('\t')
        if len(parts) == 3:
            add_s, del_s, path = parts
            added = int(add_s) if add_s.isdigit() else 0
            deleted = int(del_s) if del_s.isdigit() else 0
            stats[path] = (added, deleted)
    return stats


def restore_tree(before_tree, before_index_tree):
    cur_tree = snapshot_tree()
    for status, path in diff_trees(before_tree, cur_tree):
        if status == 'A':
            if os.path.lexists(path):
                os.remove(path)
            parent = os.path.dirname(path)
            while parent and parent != '.':
                try:
                    os.rmdir(parent)
                except OSError:
                    break
                parent = os.path.dirname(parent)
        else:
            subprocess.run(['git', 'checkout', before_tree, '--', path], check=True, capture_output=True)
    subprocess.run(['git', 'read-tree', before_index_tree], check=True, capture_output=True)


class LLMClient:
    def __init__(self):
        self.fake_path = os.environ.get('AI_FAKE_RESPONSE')
        self.fake_turns = None
        self.fake_idx = 0
        if self.fake_path:
            raw = open(self.fake_path, encoding='utf-8').read()
            try:
                parsed = json.loads(raw)
                if isinstance(parsed, list):
                    self.fake_turns = [item if isinstance(item, str) else json.dumps(item) for item in parsed]
                else:
                    self.fake_turns = [raw]
            except json.JSONDecodeError:
                self.fake_turns = [raw]
            self.used_model = 'fake-model'
            return

        self.key = os.environ.get('AI_API_KEY')
        self.url = os.environ.get('AI_API_URL')
        self.model = os.environ.get('AI_MODEL')
        if not (self.key and self.url and self.model):
            raise RuntimeError('AI fixer: off (AI_API_KEY, AI_API_URL or AI_MODEL not set)')
        self.tried = [m.strip() for m in self.model.split(',') if m.strip()]
        self.discovered = None
        self.active_model = None
        self.used_model = None

    def _ask_once(self, name, messages):
        body = json.dumps({'model': name, 'temperature': 0, 'messages': messages})
        req = urllib.request.Request(
            self.url,
            data=body.encode('utf-8'),
            method='POST',
            headers={'Content-Type': 'application/json', 'Authorization': f'Bearer {self.key}'},
        )
        for wait in (30, 90, None):
            try:
                with urllib.request.urlopen(req, timeout=300) as r:
                    resp = json.load(r)
                msg = resp['choices'][0]['message']
                content = msg.get('content')
                if isinstance(content, list):
                    content = '\n'.join(
                        p.get('text', '') for p in content if isinstance(p, dict) and 'text' in p
                    )
                if content is None:
                    content = ''
                print(f'AI fixer: answer of {name}')
                return content
            except Exception as e:  # noqa: BLE001
                code = getattr(e, 'code', None)
                transient = code in (429, 500, 502, 503, 504) or code is None
                print(f'AI fixer: {name} failed: {e}' + (f', again in {wait} s' if transient and wait else ''))
                if not transient or wait is None:
                    return None
                time.sleep(wait)
        return None

    def _newest_models(self):
        try:
            req = urllib.request.Request(
                self.url.rsplit('/chat/completions', 1)[0] + '/models',
                headers={
                    'Authorization': f'Bearer {self.key}',
                    'x-api-key': self.key,
                    'anthropic-version': '2023-06-01',
                },
            )
            with urllib.request.urlopen(req, timeout=60) as r:
                ids = [m.get('id', '') for m in json.load(r).get('data', [])]
        except Exception as e:  # noqa: BLE001
            print(f'AI fixer: cannot list the models: {e}')
            return []
        ids = [i.split('/', 1)[1] if i.startswith('models/') else i for i in ids]
        skip = re.compile(r'embed|image|tts|audio|live|vision|robotics|learnlm|gemma|aqa|imagen|veo|lite|nano|computer')
        ok = [i for i in ids if re.match(r'(gemini|claude)', i) and not skip.search(i) and i not in self.tried]

        def rank(i):
            nums = [float(n) for n in re.findall(r'\d+(?:\.\d+)?', i)[:2]] or [0]
            return (('preview' in i or 'exp' in i), -nums[0], not re.search(r'flash|sonnet|hydrogen', i), i)

        return sorted(ok, key=rank)[:5]

    def chat(self, messages):
        if self.fake_turns is not None:
            if self.fake_idx >= len(self.fake_turns):
                return json.dumps({
                    'thought': 'No more fake responses',
                    'done': True,
                    'status': 'cannot_fix',
                    'summary': 'Fake response list exhausted',
                    'evolution_notes': '',
                })
            ans = self.fake_turns[self.fake_idx]
            self.fake_idx += 1
            return ans

        if self.active_model:
            ans = self._ask_once(self.active_model, messages)
            if ans is not None:
                return ans

        for name in self.tried:
            if name == self.active_model:
                continue
            ans = self._ask_once(name, messages)
            if ans is not None:
                self.active_model = name
                self.used_model = name
                return ans

        if os.environ.get('AI_DISCOVER', '1') == '1':
            if self.discovered is None:
                self.discovered = self._newest_models()
            for name in self.discovered:
                if name == self.active_model:
                    continue
                ans = self._ask_once(name, messages)
                if ans is not None:
                    if self.active_model is None:
                        print(f'::warning::AI fixer: the configured model failed, {name} answered; set AI_MODEL to it.')
                    self.active_model = name
                    self.used_model = name
                    return ans
        return None


class AgentSession:
    def __init__(self, base, up, log_path, allow_path, sync_log='', upstream_url='', sync_failed=False):
        self.base = base
        self.up = up
        self.log_path = log_path
        self.allow_path = allow_path
        self.sync_log = sync_log
        self.upstream_url = upstream_url or 'https://github.com/MorpheApp/morphe-patches'
        self.sync_failed = sync_failed

        self.allow_set = set()
        if allow_path and os.path.exists(allow_path):
            self.allow_set = {
                l.strip() for l in open(allow_path, encoding='utf-8')
                if l.strip() and not l.startswith('#')
            }

        self.max_steps = int(os.environ.get('AI_MAX_STEPS', '14'))
        self.max_builds = int(os.environ.get('AI_MAX_BUILDS', '4'))
        self.max_lines = int(os.environ.get('AI_MAX_LINES', '120'))
        self.pr_max_lines = int(os.environ.get('AI_PR_MAX_LINES', '400'))
        self.max_context_chars = int(os.environ.get('AI_MAX_CONTEXT_CHARS', '180000'))
        self.skip_final_build = os.environ.get('AI_SKIP_FINAL_BUILD') == '1'

        self.builds_used = 0
        self.last_full_build_passed = False
        self.dirty_since_full_build = True
        self.upstream_history_fetched = False

        self.before_tree = snapshot_tree()
        self.before_index_tree = run_cmd(['git', 'write-tree']).stdout.strip()
        self.xessex_orig = {}

    def _get_orig_xessex_stats(self, path):
        if path not in self.xessex_orig:
            raw = git_show_text(self.before_tree, path)
            if raw is None:
                self.xessex_orig[path] = None
            else:
                self.xessex_orig[path] = (len(raw.splitlines()), len(PATCH_DECL_RE.findall(raw)))
        return self.xessex_orig[path]

    def _check_xessex_content(self, path, new_text):
        if not is_xessex_path(path, self.allow_set):
            return None
        orig = self._get_orig_xessex_stats(path)
        if orig is None:
            return None
        orig_lines, orig_decls = orig
        new_lines = len(new_text.splitlines())
        new_decls = len(PATCH_DECL_RE.findall(new_text))
        if orig_lines >= 10 and new_lines < int(orig_lines * 0.6):
            return f'Refused: edit shrinks Xessex file {path} from {orig_lines} to {new_lines} lines (>40% reduction).'
        if new_decls < orig_decls:
            return f'Refused: edit reduces patch declarations in Xessex file {path} ({orig_decls} -> {new_decls}).'
        return None

    # ---- Tool implementations ----

    def tool_read_log(self, which='build', tail=200, grep=None):
        target = self.sync_log if which == 'sync' and self.sync_log else self.log_path
        if not target or not os.path.exists(target):
            return f'Log file not found: {target}'
        try:
            tail = max(1, min(int(tail), 500))
        except (TypeError, ValueError):
            tail = 200
        lines = open(target, encoding='utf-8', errors='replace').read().splitlines()
        cwd = os.getcwd().rstrip('/') + '/'
        lines = [l.replace(cwd, '') for l in lines]
        if grep:
            try:
                rx = re.compile(grep)
                lines = [l for l in lines if rx.search(l)]
            except re.error as e:
                return f'Invalid regex for grep: {e}'
        chunk = '\n'.join(lines[-tail:])
        return chunk[-16000:] if chunk else '(log empty or no matches)'

    def tool_list_files(self, path='', pattern=None, ref='local', limit=100):
        try:
            limit = max(1, min(int(limit), 200))
        except (TypeError, ValueError):
            limit = 100
        pref = resolve_repo_path(path) if path else ''
        if path and pref is None:
            return 'Invalid path.'
        if ref == 'local':
            r = run_cmd(['git', 'ls-files', '-co', '--exclude-standard'])
            files = r.stdout.splitlines()
        elif ref in ('upstream', 'base'):
            git_ref = self.up if ref == 'upstream' else self.base
            r = run_cmd(['git', 'ls-tree', '-r', '--name-only', git_ref])
            if r.returncode != 0:
                return f'Ref {git_ref} unavailable: {r.stderr.strip()}'
            files = r.stdout.splitlines()
        else:
            return f'Unsupported ref: {ref}'
        if pref:
            files = [f for f in files if f == pref or f.startswith(pref.rstrip('/') + '/')]
        if pattern:
            try:
                rx = re.compile(pattern)
                files = [f for f in files if rx.search(f)]
            except re.error as e:
                return f'Invalid pattern regex: {e}'
        total = len(files)
        shown = files[:limit]
        out = '\n'.join(shown)
        if total > limit:
            out += f'\n... ({total - limit} more files omitted)'
        return out or '(no matching files)'

    def tool_read_file(self, path, ref='local', start_line=1, end_line=250):
        p = resolve_repo_path(path)
        if not p:
            return f'Invalid path: {path}'
        try:
            start_line = max(1, int(start_line))
            end_line = max(start_line, int(end_line))
        except (TypeError, ValueError):
            start_line, end_line = 1, 250
        if end_line - start_line + 1 > 300:
            end_line = start_line + 299

        if ref == 'local':
            if not os.path.exists(p):
                return f'Local file does not exist: {p}'
            text = open(p, encoding='utf-8', errors='replace').read()
        elif ref in ('upstream', 'base'):
            git_ref = self.up if ref == 'upstream' else self.base
            text = git_show_text(git_ref, p)
            if text is None:
                return f'File {p} not found at {ref} ({git_ref[:7]})'
        else:
            return f'Unsupported ref: {ref}'

        lines = text.splitlines()
        total = len(lines)
        if start_line > total:
            return f'{p} has only {total} lines (requested {start_line}-{end_line}).'
        slice_lines = lines[start_line - 1:end_line]
        numbered = '\n'.join(f'{i:5d} {l}' for i, l in enumerate(slice_lines, start=start_line))
        return f'[{p} @ {ref}, lines {start_line}-{min(end_line, total)} of {total}]\n{numbered}'[:16000]

    def tool_search_code(self, query, path='', ref='local', limit=60):
        if not isinstance(query, str) or not query:
            return 'query is required.'
        try:
            limit = max(1, min(int(limit), 120))
        except (TypeError, ValueError):
            limit = 60
        pref = resolve_repo_path(path) if path else ''
        if path and pref is None:
            return 'Invalid path.'
        if ref == 'local':
            cmd = ['git', 'grep', '-n', '-E', '--untracked', '-e', query]
            if pref:
                cmd.extend(['--', pref])
        elif ref == 'upstream':
            cmd = ['git', 'grep', '-n', '-E', '-e', query, self.up]
            if pref:
                cmd.extend(['--', pref])
        else:
            return f'Unsupported ref: {ref}'
        r = run_cmd(cmd)
        if r.returncode not in (0, 1):
            return f'search error: {r.stderr.strip()}'
        lines = r.stdout.splitlines()
        if not lines:
            return '(no matches)'
        shown = lines[:limit]
        out = '\n'.join(shown)
        if len(lines) > limit:
            out += f'\n... ({len(lines) - limit} more matches omitted)'
        return out[:12000]

    def _ensure_upstream_history(self):
        if self.upstream_history_fetched:
            return
        self.upstream_history_fetched = True
        r = run_cmd(['git', 'rev-list', '--count', f'{self.base}..{self.up}'])
        if r.returncode == 0 and r.stdout.strip().isdigit() and int(r.stdout.strip()) > 0:
            return
        since = run_cmd(['git', 'log', '-1', '--format=%cI', self.base]).stdout.strip()
        if since and self.upstream_url:
            run_cmd(['git', 'fetch', '-q', f'--shallow-since={since}', self.upstream_url, self.up], timeout=60)

    def tool_git_upstream(self, action='diff_stat', path='', commit='', limit=20):
        try:
            limit = max(1, min(int(limit), 50))
        except (TypeError, ValueError):
            limit = 20
        pref = resolve_repo_path(path) if path else ''
        if path and pref is None:
            return 'Invalid path.'

        if action == 'diff_stat':
            cmd = ['git', 'diff', '--stat', self.base, self.up]
            if pref:
                cmd.extend(['--', pref])
            return (run_cmd(cmd).stdout or '(no diff)')[:12000]
        if action == 'diff_file':
            if not pref:
                return 'path is required for diff_file.'
            r = run_cmd(['git', 'diff', '-U3', self.base, self.up, '--', pref])
            return (r.stdout or f'(no diff for {pref} between base and upstream)')[:16000]
        if action == 'log':
            self._ensure_upstream_history()
            cmd = ['git', 'log', '--oneline', f'-n{limit}', f'{self.base}..{self.up}']
            if pref:
                cmd.extend(['--', pref])
            r = run_cmd(cmd)
            return (r.stdout or r.stderr or '(no commits found)')[:12000]
        if action == 'show_commit':
            if not isinstance(commit, str) or not re.match(r'^[0-9A-Za-z_./^-]{4,40}$', commit) or commit.startswith('-'):
                return 'Invalid commit ref.'
            self._ensure_upstream_history()
            cmd = ['git', 'show', '--stat', '-p', commit]
            if pref:
                cmd.extend(['--', pref])
            r = run_cmd(cmd)
            return (r.stdout or r.stderr or '(empty commit)')[:16000]
        return f'Unknown git_upstream action: {action}'

    def tool_inspect_ci(self, action='list_runs', run_id='', limit=5):
        repo = os.environ.get('GITHUB_REPOSITORY', '')
        if not repo:
            return 'CI inspection unavailable: GITHUB_REPOSITORY not set.'
        try:
            limit = max(1, min(int(limit), 15))
        except (TypeError, ValueError):
            limit = 5
        if action == 'list_runs':
            r = run_cmd([
                'gh', 'run', 'list', '-R', repo, '--limit', str(limit),
                '--json', 'databaseId,workflowName,status,conclusion,createdAt,headBranch,event',
            ])
            if r.returncode != 0:
                return f'gh run list unavailable: {(r.stderr or r.stdout).strip()}'
            return r.stdout[:12000]
        if action == 'failed_log':
            if not re.match(r'^\d+$', str(run_id)):
                return 'run_id must be numeric.'
            r = run_cmd(['gh', 'run', 'view', str(run_id), '-R', repo, '--log-failed'])
            if r.returncode != 0:
                return f'gh run view failed: {(r.stderr or r.stdout).strip()}'
            lines = r.stdout.splitlines()
            errs = extract_errors(r.stdout, max_chars=8000)
            tail = '\n'.join(lines[-150:])
            return (f'--- Extracted errors ---\n{errs}\n\n--- Tail ---\n{tail}')[:16000]
        return f'Unknown inspect_ci action: {action}'

    def tool_edit_file(self, path, search, replace):
        p = resolve_repo_path(path)
        if not p:
            return f'Invalid path: {path}'
        if is_protected(p):
            return f'Refused: {p} is a protected file.'
        if not os.path.exists(p):
            return f'File does not exist: {p}'
        if not isinstance(search, str) or not search or not isinstance(replace, str):
            return 'search (non-empty string) and replace (string) are required.'
        cur = open(p, encoding='utf-8').read()
        cnt = cur.count(search)
        if cnt != 1:
            return f'Refused: search text found {cnt} times in {p} (must match exactly once).'
        new_text = cur.replace(search, replace, 1)
        x_err = self._check_xessex_content(p, new_text)
        if x_err:
            return x_err
        mode = os.stat(p).st_mode
        with open(p, 'w', encoding='utf-8') as f:
            f.write(new_text)
        os.chmod(p, mode)
        self.dirty_since_full_build = True
        return f'Edited {p} successfully.'

    def tool_write_file(self, path, content):
        p = resolve_repo_path(path)
        if not p:
            return f'Invalid path: {path}'
        if is_protected(p):
            return f'Refused: {p} is a protected file.'
        if not isinstance(content, str):
            return 'content must be a string.'
        if is_xessex_path(p, self.allow_set) and os.path.exists(p):
            return f'Refused: cannot overwrite existing Xessex file {p} with write_file; use edit_file.'
        mode = os.stat(p).st_mode if os.path.exists(p) else None
        os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
        with open(p, 'w', encoding='utf-8') as f:
            f.write(content)
        if mode is not None:
            os.chmod(p, mode)
        self.dirty_since_full_build = True
        return f'Wrote {p} ({len(content.splitlines())} lines).'

    def tool_copy_from_upstream(self, path, track_in_manifest=True):
        p = resolve_repo_path(path)
        if not p:
            return f'Invalid path: {path}'
        if is_protected(p):
            return f'Refused: {p} is a protected file.'
        if is_xessex_path(p, self.allow_set) or p in NEVER_OVERWRITE_UPSTREAM:
            return f'Refused: {p} is an owned/adapted file and must not be overwritten from upstream.'
        data = git_show(self.up, p)
        if data is None:
            return f'File {p} does not exist in upstream {self.up[:7]}.'
        os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
        with open(p, 'wb') as f:
            f.write(data)
        msg = f'Copied {p} from upstream {self.up[:7]}.'
        if track_in_manifest and not is_sync_dir_path(p) and os.path.exists('scripts/upstream-files.txt'):
            lines = open('scripts/upstream-files.txt', encoding='utf-8').read().splitlines()
            header = [l for l in lines if l.startswith('#')]
            listed = {l.strip() for l in lines if l.strip() and not l.startswith('#')}
            if p not in listed:
                listed.add(p)
                with open('scripts/upstream-files.txt', 'w', encoding='utf-8') as mf:
                    mf.write('\n'.join(header + sorted(listed)) + '\n')
                msg += ' Added to scripts/upstream-files.txt.'
        self.dirty_since_full_build = True
        return msg

    def tool_run_sync(self, extra_env=None):
        env = os.environ.copy()
        if isinstance(extra_env, dict):
            for k, v in extra_env.items():
                if k in ('ALL_VERSIONS', 'KEEP_LIBRARY') and str(v) in ('0', '1'):
                    env[k] = str(v)
        r = run_cmd(['bash', 'scripts/sync-upstream.sh', self.upstream_url, self.up], env=env, timeout=180)
        combined = (r.stdout or '') + ('\n' + r.stderr if r.stderr else '')
        if self.sync_log:
            with open(self.sync_log, 'w', encoding='utf-8') as f:
                f.write(combined)
        self.dirty_since_full_build = True
        tail = '\n'.join(combined.splitlines()[-120:])
        return f'run_sync exited with {r.returncode}.\n{tail}'[-14000:]

    def tool_run_build(self, task='full', count_budget=True):
        if count_budget:
            if self.builds_used >= self.max_builds:
                return f'Build budget exhausted ({self.max_builds} builds max).'
            self.builds_used += 1

        if os.path.exists('gradlew'):
            os.chmod('gradlew', 0o755)
        if task == 'strings':
            cmd = ['./gradlew', ':patches:checkStringResources']
        elif task == 'kotlin':
            cmd = ['./gradlew', ':patches:compileKotlin']
        elif task == 'full':
            cmd = ['bash', '-c', './gradlew :patches:checkStringResources && ./gradlew :patches:buildAndroid -PpatchesName="Xessex"']
        else:
            return f'Unknown build task: {task}'

        r = run_cmd(cmd, timeout=600)
        combined = (r.stdout or '') + ('\n' + r.stderr if r.stderr else '')
        if self.log_path:
            with open(self.log_path, 'w', encoding='utf-8') as f:
                f.write(combined)
        if task == 'full':
            self.last_full_build_passed = (r.returncode == 0)
            self.dirty_since_full_build = False
        if r.returncode == 0:
            return f'Build task "{task}" PASSED (exit 0).'
        errs = extract_errors(combined, max_chars=10000)
        return f'Build task "{task}" FAILED (exit {r.returncode}).\n{errs}'

    def execute_action(self, action):
        if not isinstance(action, dict):
            return 'Malformed action (must be JSON object).'
        tool = action.get('tool')
        args = action.get('args') or {}
        if not isinstance(args, dict):
            return f'Malformed args for {tool} (must be object).'
        dispatch = {
            'read_log': lambda: self.tool_read_log(**{k: args[k] for k in ('which', 'tail', 'grep') if k in args}),
            'list_files': lambda: self.tool_list_files(**{k: args[k] for k in ('path', 'pattern', 'ref', 'limit') if k in args}),
            'read_file': lambda: self.tool_read_file(**{k: args[k] for k in ('path', 'ref', 'start_line', 'end_line') if k in args}),
            'search_code': lambda: self.tool_search_code(**{k: args[k] for k in ('query', 'path', 'ref', 'limit') if k in args}),
            'git_upstream': lambda: self.tool_git_upstream(**{k: args[k] for k in ('action', 'path', 'commit', 'limit') if k in args}),
            'inspect_ci': lambda: self.tool_inspect_ci(**{k: args[k] for k in ('action', 'run_id', 'limit') if k in args}),
            'edit_file': lambda: self.tool_edit_file(**{k: args[k] for k in ('path', 'search', 'replace') if k in args}),
            'write_file': lambda: self.tool_write_file(**{k: args[k] for k in ('path', 'content') if k in args}),
            'copy_from_upstream': lambda: self.tool_copy_from_upstream(**{k: args[k] for k in ('path', 'track_in_manifest') if k in args}),
            'run_sync': lambda: self.tool_run_sync(**{k: args[k] for k in ('extra_env',) if k in args}),
            'run_build': lambda: self.tool_run_build(**{k: args[k] for k in ('task',) if k in args}),
        }
        fn = dispatch.get(tool)
        if not fn:
            return f'Unknown tool: {tool}'
        try:
            return fn()
        except TypeError as e:
            return f'Invalid arguments for {tool}: {e}'
        except subprocess.TimeoutExpired:
            return f'Tool {tool} timed out.'
        except Exception as e:  # noqa: BLE001
            return f'Tool {tool} raised {type(e).__name__}: {e}'

    def verify_and_classify(self, summary, evolution_notes):
        after_tree = snapshot_tree()
        changes = diff_trees(self.before_tree, after_tree)
        if not changes:
            return False, 'No files were changed.'

        # 1. Protected path check (also catches indirect changes from run_sync).
        for _, p in changes:
            if is_protected(p):
                return False, f'Protected file was modified: {p}'

        # 2. Xessex invariants check across all changed files.
        for status, p in changes:
            if not is_xessex_path(p, self.allow_set):
                continue
            if status == 'D':
                return False, f'Xessex file was deleted: {p}'
            err = self._check_xessex_content(p, open(p, encoding='utf-8', errors='replace').read())
            if err:
                return False, err

        # 3. Line count & Tier classification.
        stats = diff_numstat(self.before_tree, after_tree)
        non_upstream_lines = 0
        tier1_eligible = os.environ.get('AI_ALWAYS_PR', '0') != '1'
        changed_files = []

        for status, p in changes:
            changed_files.append((status, p))
            if p == 'scripts/upstream-files.txt':
                continue
            is_verbatim_up = False
            if status in ('A', 'M') and os.path.exists(p):
                up_bytes = git_show(self.up, p)
                if up_bytes is not None and open(p, 'rb').read() == up_bytes:
                    is_verbatim_up = True
            if is_verbatim_up:
                continue

            added, deleted = stats.get(p, (0, 0))
            non_upstream_lines += added + deleted
            if p not in self.allow_set and not (is_xessex_path(p, self.allow_set) and status != 'D'):
                tier1_eligible = False

        if non_upstream_lines > self.pr_max_lines:
            return False, f'Too many non-upstream lines changed: {non_upstream_lines} (limit {self.pr_max_lines}).'

        if non_upstream_lines > self.max_lines:
            tier1_eligible = False

        mode = 'direct' if tier1_eligible else 'pr'

        # 4. Write metadata & PR report.
        gd = run_cmd(['git', 'rev-parse', '--git-dir']).stdout.strip()
        names = ', '.join(os.path.basename(p) for _, p in changed_files[:8])
        if len(changed_files) > 8:
            names += f', +{len(changed_files) - 8} more'
        with open(os.path.join(gd, 'ai-fixed'), 'a', encoding='utf-8') as f:
            f.write(f'{summary} [{names}]\n')
        with open(os.path.join(gd, 'ai-mode'), 'w', encoding='utf-8') as f:
            f.write(mode + '\n')

        diff_stat_out = run_cmd(['git', 'diff', '--stat', '--no-renames', self.before_tree, after_tree]).stdout.strip()
        report = [
            f'## Root Cause & Fix Summary',
            summary or '(none)',
            '',
            f'- **Mode:** `{mode}`',
            f'- **Upstream commit range:** `{self.base[:7]}..{self.up[:7]}`',
            f'- **Non-upstream changed lines:** {non_upstream_lines}',
            '',
            '## Changes Made',
            '```',
            diff_stat_out,
            '```',
        ]
        if evolution_notes:
            report.extend(['', '## Evolution / Sync Notes', evolution_notes])
        with open(os.path.join(gd, 'ai-report.md'), 'w', encoding='utf-8') as f:
            f.write('\n'.join(report) + '\n')

        return True, mode

    def build_prompts(self):
        rules = open('AGENTS.md', encoding='utf-8').read() if os.path.exists('AGENTS.md') else ''
        system = rules + '''

## Autonomous CI Agent Mode

You are running inside `scripts/build-sync.sh` as an autonomous tool-using coding agent.
You can inspect full build/sync logs, local files, scripts, Morphe upstream code/diffs/commits,
and recent GitHub Actions runs; edit files; copy missing upstream files (including `.proto` or
resource dependencies); re-run `scripts/sync-upstream.sh`; and run Gradle verification builds.

### Available Tools
Invoke tools by returning JSON:
{"thought": "<brief reasoning>", "actions": [{"tool": "<name>", "args": {...}}]}
(At most 6 actions per turn.)

Tool reference:
1. `read_log`: `{"which": "build"|"sync", "tail": 200, "grep": "<optional regex>"}`
2. `list_files`: `{"path": "", "pattern": "<optional regex>", "ref": "local"|"upstream"|"base", "limit": 100}`
3. `read_file`: `{"path": "...", "ref": "local"|"upstream"|"base", "start_line": 1, "end_line": 250}`
4. `search_code`: `{"query": "<regex>", "path": "", "ref": "local"|"upstream", "limit": 60}`
5. `git_upstream`: `{"action": "log"|"diff_stat"|"diff_file"|"show_commit", "path": "", "commit": "", "limit": 20}`
6. `inspect_ci`: `{"action": "list_runs"|"failed_log", "run_id": "", "limit": 5}`
7. `edit_file`: `{"path": "...", "search": "<exact unique substring>", "replace": "<new text>"}`
8. `write_file`: `{"path": "...", "content": "<full file text>"}` (for new files or non-Xessex scripts)
9. `copy_from_upstream`: `{"path": "...", "track_in_manifest": true}` (copies verbatim from upstream and tracks in `scripts/upstream-files.txt`)
10. `run_sync`: `{"extra_env": {"ALL_VERSIONS": "0"|"1", "KEEP_LIBRARY": "0"|"1"}}`
11. `run_build`: `{"task": "full"|"kotlin"|"strings"}` (run `"full"` before finishing!)

### When Finished
Return JSON:
{"thought": "<final reasoning>", "done": true, "status": "fixed"|"cannot_fix",
 "summary": "<concise explanation of root cause and fix>",
 "evolution_notes": "<optional explanation if you improved sync scripts or config for PR review>"}

### Rules & Tiers
- **Tier 1 (auto-committed to `main`):** fixes only in `scripts/upstream-adapt.txt`, Xessex files (minimal API adaptations preserving all features/keys), or verbatim upstream files + `scripts/upstream-files.txt`.
- **Tier 2 (opened as a PR for human review):** if root cause is a bug/omission in `scripts/sync_upstream.py`, `scripts/sync-upstream.sh`, `scripts/add_missing.py`, `scripts/merge3.py`, `scripts/upstream-adapt.txt`, `gradle/libs.versions.toml`, or `build.gradle.kts`, fix it cleanly and verify `run_sync` + `run_build("full")`.
- **Never** modify `.github/workflows/*`, `scripts/ai_fix.py`, `AGENTS.md`, or `CheckStringResources.kt`, and never delete/disable Xessex patches or tests to make a build pass.
- Output ONLY a single valid JSON object per turn. No extra prose outside JSON.
'''

        log_text = open(self.log_path, encoding='utf-8', errors='replace').read() if os.path.exists(self.log_path) else ''
        errs = extract_errors(log_text)
        status_short = run_cmd(['git', 'status', '--short']).stdout.strip()[:6000]
        diff_stat = run_cmd(['git', 'diff', '--stat', self.base, self.up]).stdout.strip()[:6000]
        scripts_list = '\n'.join(sorted(
            f for f in run_cmd(['git', 'ls-files', 'scripts']).stdout.splitlines() if f
        ))
        mode_desc = 'SYNC SCRIPT FAILED' if self.sync_failed else 'BUILD FAILED AFTER SYNC'
        user = (
            f'## Status: {mode_desc}\n'
            f'- Upstream base: `{self.base}`\n'
            f'- Upstream target: `{self.up}`\n'
            f'- Budgets: max {self.max_steps} turns, max {self.max_builds} builds\n\n'
            f'## Extracted Errors\n```\n{errs or "(none)"}\n```\n\n'
            f'## Working Tree Status (`git status --short`)\n```\n{status_short or "(clean)"}\n```\n\n'
            f'## Upstream Diff Stat (`{self.base[:7]}..{self.up[:7]}`)\n```\n{diff_stat or "(none)"}\n```\n\n'
            f'## Scripts in `scripts/`\n```\n{scripts_list}\n```\n\n'
            f'Investigate the root cause using tools, apply the cleanest fix, verify with `run_build("full")`, '
            f'and then reply with `done: true`.'
        )
        return system, user

    def _trim_messages(self, messages):
        def total_chars(msgs):
            return sum(len(m.get('content', '')) for m in msgs)

        while len(messages) > 4 and total_chars(messages) > self.max_context_chars:
            # Summarize/drop oldest assistant+user tool pair after initial prompt (index 2, 3).
            dropped = messages[3].get('content', '')[:300]
            messages[2:4] = [{'role': 'user', 'content': f'[Earlier turn compacted: {dropped}...]'}]
        return messages

    def run(self, client):
        system, user = self.build_prompts()
        if os.environ.get('AI_PROMPT_OUT'):
            with open(os.environ['AI_PROMPT_OUT'], 'w', encoding='utf-8') as f:
                f.write(system + '\n=====\n' + user)

        messages = [
            {'role': 'system', 'content': system},
            {'role': 'user', 'content': user},
        ]
        format_retries = 0
        steps = 0

        while steps < self.max_steps:
            self._trim_messages(messages)
            raw = client.chat(messages)
            if raw is None:
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            obj = extract_json_object(raw)
            if obj is None:
                format_retries += 1
                if format_retries > 2:
                    print('AI fixer: aborted after repeated invalid JSON responses')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1
                messages.append({'role': 'assistant', 'content': raw})
                messages.append({
                    'role': 'user',
                    'content': 'Your last message was not valid JSON. Reply ONLY with one valid JSON object matching the schema.',
                })
                continue

            format_retries = 0
            messages.append({'role': 'assistant', 'content': raw})

            if obj.get('done'):
                status = obj.get('status')
                summary = str(obj.get('summary') or obj.get('note') or '(none)').strip()
                evo = str(obj.get('evolution_notes') or '').strip()
                print(f'AI fixer note: {summary}')
                if status != 'fixed':
                    print(f'AI fixer: agent reported {status}: {summary}')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1

                if not self.skip_final_build and (self.dirty_since_full_build or not self.last_full_build_passed):
                    build_res = self.tool_run_build('full', count_budget=False)
                    if not self.last_full_build_passed:
                        steps += 1
                        if steps < self.max_steps:
                            messages.append({
                                'role': 'user',
                                'content': f'Verification full build FAILED after your `done: true`:\n{build_res}\nPlease fix the remaining error before finishing.',
                            })
                            continue
                        print('AI fixer: refused because final verification build failed')
                        restore_tree(self.before_tree, self.before_index_tree)
                        return 1

                ok, detail = self.verify_and_classify(summary, evo)
                if not ok:
                    print(f'AI fixer: refused by guardrail: {detail}')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1
                print(f'AI fixer: verified fix accepted in mode={detail}')
                return 0

            actions = obj.get('actions')
            if not isinstance(actions, list) or not actions:
                steps += 1
                messages.append({
                    'role': 'user',
                    'content': 'Return either `actions` (non-empty list of tool calls) or `done: true`.',
                })
                continue

            results = []
            for idx, act in enumerate(actions[:6], start=1):
                tool_name = act.get('tool') if isinstance(act, dict) else 'invalid'
                res = self.execute_action(act)
                results.append(f'### Action {idx}: {tool_name}\n{res}')
            steps += 1
            remaining = self.max_steps - steps
            feedback = '\n\n'.join(results) + f'\n\n[Remaining turns: {remaining}, builds used: {self.builds_used}/{self.max_builds}]'
            messages.append({'role': 'user', 'content': feedback[:40000]})

        print('AI fixer: step budget exhausted without verified fix')
        restore_tree(self.before_tree, self.before_index_tree)
        return 1


def parse_args(argv):
    parser = argparse.ArgumentParser(description='Autonomous AI fixer for sync builds')
    parser.add_argument('base')
    parser.add_argument('up')
    parser.add_argument('log_path')
    parser.add_argument('allow_path')
    parser.add_argument('legacy_mode', nargs='?', default=None)
    parser.add_argument('--sync-log', default='')
    parser.add_argument('--upstream-url', default='https://github.com/MorpheApp/morphe-patches')
    parser.add_argument('--sync-failed', action='store_true')
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        client = LLMClient()
    except RuntimeError as e:
        print(str(e))
        return 1
    session = AgentSession(
        base=args.base,
        up=args.up,
        log_path=args.log_path,
        allow_path=args.allow_path,
        sync_log=args.sync_log,
        upstream_url=args.upstream_url,
        sync_failed=args.sync_failed,
    )
    return session.run(client)


if __name__ == '__main__':
    sys.exit(main())

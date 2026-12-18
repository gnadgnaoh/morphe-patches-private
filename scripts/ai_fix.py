"""Autonomous unrestricted build-fixer agent for scripts/build-sync.sh.

    ai_fix.py <upstream_base> <upstream_now> <build_log> <allow_list>
              [--sync-log <path>] [--upstream-url <url>] [--sync-failed]

Runs a bounded multi-turn ReAct JSON agent over OpenAI-compatible chat completions
with full repository authority solely to diagnose and fix build/sync failures.

Technical boundaries (only what cannot be changed safely in CI):
- `.git/*`, `.github/workflows/*` (GITHUB_TOKEN cannot push workflow edits), and
  `gradlew`/`gradlew.bat` (the build runner itself).
- Any modified `scripts/*.py` or `scripts/*.sh` must pass syntax verification.
- The full build (`:patches:checkStringResources` + `:patches:buildAndroid -PpatchesName="Xessex"`)
  must exit 0 on the exact final tree and produce `patches/build/libs/patches-*.mpp`
  (unless `AI_SKIP_FINAL_BUILD=1` in unit tests).

Verified fixes route directly to `main` (`ai-mode = "direct"`), unless `AI_ALWAYS_PR=1`.
"""
import argparse
import glob
import json
import os
import re
import signal
import subprocess
import sys
import tempfile
import time
import urllib.request

HARNESS_EXACT = {
    'gradlew',
    'gradlew.bat',
}
HARNESS_PREFIXES = (
    '.git/',
    '.github/workflows/',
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

SECRET_ENV_KEYS = (
    'AI_API_KEY',
    'GH_TOKEN',
    'GITHUB_TOKEN',
    'PATCHES_TOKEN',
    'AWS_ACCESS_KEY_ID',
    'AWS_SECRET_ACCESS_KEY',
)

REMOTE_WRITE_RE = re.compile(
    r'\bgit\s+(?:-[Cc]\s+\S+\s+)*push\b|'
    r'\bgh\s+(?:pr|release|issue|workflow|run\s+rerun|api\b.*-X\s*(?:POST|PUT|PATCH|DELETE))\b'
)


def log(msg):
    print(msg, flush=True)


def run_cmd(cmd, env=None, timeout=120):
    return subprocess.run(cmd, capture_output=True, text=True, env=env, timeout=timeout)


def run_cmd_to_file(cmd, out_path, env=None, timeout=300):
    """Run cmd redirecting stdout/stderr to a regular file so background daemons
    (such as Gradle daemon) keeping FDs open cannot deadlock communicate()."""
    with open(out_path, 'w', encoding='utf-8', errors='replace') as f:
        proc = subprocess.Popen(
            cmd,
            stdin=subprocess.DEVNULL,
            stdout=f,
            stderr=subprocess.STDOUT,
            env=env,
            start_new_session=True,
        )
        timed_out = False
        try:
            rc = proc.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            timed_out = True
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            proc.wait()
            rc = 124
    with open(out_path, 'r', encoding='utf-8', errors='replace') as f:
        text = f.read()
    if timed_out:
        text += f'\n[Timed out after {timeout}s]\n'
        with open(out_path, 'w', encoding='utf-8', errors='replace') as f:
            f.write(text)
    return rc, text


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


def is_harness_protected(path):
    if path in HARNESS_EXACT:
        return True
    return any(path.startswith(pref) for pref in HARNESS_PREFIXES)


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
            j = i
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
    fence = re.search(r'```(?:json)?\s*(.*?)```', s, re.S | re.I)
    if fence:
        candidate = fence.group(1).strip()
        try:
            obj = json.loads(candidate)
            if isinstance(obj, dict):
                return obj
        except json.JSONDecodeError:
            s = candidate
    try:
        obj = json.loads(s)
        if isinstance(obj, dict):
            return obj
    except json.JSONDecodeError:
        pass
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
    r = subprocess.run(['git', '-c', 'core.quotePath=false', 'diff', '--name-status', '--no-renames', t1, t2],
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
    r = subprocess.run(['git', '-c', 'core.quotePath=false', 'diff', '--numstat', '--no-renames', t1, t2],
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


def rank_discovered_models(ids, tried):
    clean = [i.split('/', 1)[1] if i.startswith('models/') else i for i in ids]
    skip = re.compile(r'embed|image|tts|audio|live|vision|robotics|learnlm|gemma|aqa|imagen|veo|lite|nano|computer|argon')
    tried_set = set(tried or ())
    ok = [i for i in clean if re.match(r'(gemini|claude)', i) and not skip.search(i) and i not in tried_set]

    def rank(i):
        nums = [float(n) for n in re.findall(r'\d+(?:\.\d+)?', i)[:2]] or [0]
        return (not re.search(r'flash|hydrogen|sonnet', i), ('preview' in i or 'exp' in i), -nums[0], i)

    return sorted(ok, key=rank)[:6]


class LLMClient:
    def __init__(self):
        self.fake_path = os.environ.get('AI_FAKE_RESPONSE')
        self.fake_turns = None
        self.fake_idx = 0
        if self.fake_path:
            with open(self.fake_path, encoding='utf-8') as f:
                raw = f.read()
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
        self.dropped_opts = {}

    def _ask_once(self, name, messages):
        http_timeout = int(os.environ.get('AI_HTTP_TIMEOUT', '180'))
        effort = os.environ.get('AI_REASONING_EFFORT', 'low').strip()
        dropped = self.dropped_opts.setdefault(name, set())
        attempt = 0
        while True:
            payload = {'model': name, 'temperature': 0, 'messages': messages}
            if 'response_format' not in dropped:
                payload['response_format'] = {'type': 'json_object'}
            if effort and 'reasoning_effort' not in dropped:
                payload['reasoning_effort'] = effort
            req = urllib.request.Request(
                self.url,
                data=json.dumps(payload).encode('utf-8'),
                method='POST',
                headers={'Content-Type': 'application/json', 'Authorization': f'Bearer {self.key}'},
            )
            t0 = time.monotonic()
            log(f'AI fixer: asking {name}...')
            try:
                with urllib.request.urlopen(req, timeout=http_timeout) as r:
                    resp = json.load(r)
                choice = resp['choices'][0]
                finish_reason = choice.get('finish_reason') or '?'
                msg = choice['message']
                content = msg.get('content')
                if isinstance(content, list):
                    content = '\n'.join(
                        p.get('text', '') for p in content if isinstance(p, dict) and 'text' in p
                    )
                if content is None:
                    content = ''
                elapsed = time.monotonic() - t0
                log(f'AI fixer: answer of {name} ({elapsed:.1f}s, {len(content)} chars, finish={finish_reason})')
                return content
            except Exception as e:  # noqa: BLE001
                err_body = ''
                if hasattr(e, 'read'):
                    try:
                        err_body = e.read().decode('utf-8', 'replace').replace('\n', ' ').strip()
                    except Exception:  # noqa: BLE001
                        err_body = ''
                snippet = f' [{err_body[:200]}]' if err_body else ''
                code = getattr(e, 'code', None)
                if code == 400:
                    if effort and 'reasoning_effort' not in dropped:
                        log(f'AI fixer: {name} HTTP 400{snippet}; retrying without reasoning_effort')
                        dropped.add('reasoning_effort')
                        continue
                    if 'response_format' not in dropped:
                        log(f'AI fixer: {name} HTTP 400{snippet}; retrying without response_format')
                        dropped.add('response_format')
                        continue
                    log(f'AI fixer: {name} failed: {e}{snippet}')
                    return None
                if code == 429:
                    if 'limit: 0' in err_body.lower():
                        log(f'AI fixer: {name} has zero free quota (429 limit: 0), skipping{snippet}')
                        return None
                    wait = 15 if attempt == 0 else None
                elif code in (500, 502, 503, 504):
                    waits = (5, 15, None)
                    wait = waits[attempt] if attempt < len(waits) else None
                elif code is None:
                    wait = 5 if attempt == 0 else None
                else:
                    wait = None
                log(f'AI fixer: {name} failed: {e}{snippet}' + (f', again in {wait} s' if wait else ''))
                if not wait:
                    return None
                time.sleep(wait)
                attempt += 1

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
            log(f'AI fixer: cannot list the models: {e}')
            return []
        return rank_discovered_models(ids, self.tried)

    def chat(self, messages):
        if self.fake_turns is not None:
            if self.fake_idx >= len(self.fake_turns):
                return json.dumps({
                    'thought': 'No more fake responses',
                    'done': True,
                    'status': 'cannot_fix',
                    'summary': 'Fake response list exhausted',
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
                        log(f'::warning::AI fixer: the configured model failed, {name} answered; set AI_MODEL to it.')
                    self.active_model = name
                    self.used_model = name
                    return ans
        return None


class AgentSession:
    def __init__(self, base, up, log_path, allow_path='', sync_log='', upstream_url='', sync_failed=False):
        self.base = base
        self.up = up
        self.log_path = log_path
        self.allow_path = allow_path
        self.sync_log = sync_log
        self.upstream_url = upstream_url or 'https://github.com/MorpheApp/morphe-patches'
        self.sync_failed = sync_failed

        self.max_steps = int(os.environ.get('AI_MAX_STEPS', '20'))
        self.max_builds = int(os.environ.get('AI_MAX_BUILDS', '6'))
        self.max_seconds = int(os.environ.get('AI_MAX_SECONDS', '900'))
        self.max_context_chars = int(os.environ.get('AI_MAX_CONTEXT_CHARS', '180000'))
        self.skip_final_build = os.environ.get('AI_SKIP_FINAL_BUILD') == '1'

        self.builds_used = 0
        self.last_full_build_passed = False
        self.dirty_since_full_build = True
        self.upstream_history_fetched = False

        self.before_tree = snapshot_tree()
        self.before_index_tree = run_cmd(['git', 'write-tree']).stdout.strip()

    # ---- Tool implementations ----

    def tool_read_log(self, which='build', tail=200, grep=None):
        target = self.sync_log if which == 'sync' and self.sync_log else self.log_path
        if not target or not os.path.exists(target):
            return f'Log file not found: {target}'
        try:
            tail = max(1, min(int(tail), 500))
        except (TypeError, ValueError):
            tail = 200
        with open(target, encoding='utf-8', errors='replace') as f:
            lines = f.read().splitlines()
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
            with open(p, encoding='utf-8', errors='replace') as f:
                text = f.read()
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
        if is_harness_protected(p):
            return f'Refused: {p} is harness-protected (cannot be edited in CI).'
        if not os.path.exists(p):
            return f'File does not exist: {p}'
        if not isinstance(search, str) or not search or not isinstance(replace, str):
            return 'search (non-empty string) and replace (string) are required.'
        with open(p, encoding='utf-8') as f:
            cur = f.read()
        cnt = cur.count(search)
        if cnt != 1:
            return f'Refused: search text found {cnt} times in {p} (must match exactly once).'
        new_text = cur.replace(search, replace, 1)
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
        if is_harness_protected(p):
            return f'Refused: {p} is harness-protected (cannot be edited in CI).'
        if not isinstance(content, str):
            return 'content must be a string.'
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
        if is_harness_protected(p):
            return f'Refused: {p} is harness-protected (cannot be edited in CI).'
        data = git_show(self.up, p)
        if data is None:
            return f'File {p} does not exist in upstream {self.up[:7]}.'
        os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
        with open(p, 'wb') as f:
            f.write(data)
        msg = f'Copied {p} from upstream {self.up[:7]}.'
        if track_in_manifest and not is_sync_dir_path(p) and os.path.exists('scripts/upstream-files.txt'):
            with open('scripts/upstream-files.txt', encoding='utf-8') as f:
                lines = f.read().splitlines()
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
        out_path = self.sync_log
        tmp_dir = None
        if not out_path:
            tmp_dir = tempfile.TemporaryDirectory()
            out_path = os.path.join(tmp_dir.name, 'sync.log')
        try:
            rc, combined = run_cmd_to_file(
                ['bash', 'scripts/sync-upstream.sh', self.upstream_url, self.up],
                out_path,
                env=env,
                timeout=180,
            )
        finally:
            if tmp_dir is not None:
                tmp_dir.cleanup()
        self.dirty_since_full_build = True
        tail = '\n'.join(combined.splitlines()[-120:])
        return f'run_sync exited with {rc}.\n{tail}'[-14000:]

    def tool_run_shell(self, command, timeout=60):
        if not isinstance(command, str) or not command.strip():
            return 'command must be a non-empty string.'
        if REMOTE_WRITE_RE.search(command):
            return 'Refused: remote push / GitHub write commands are not allowed from run_shell.'
        try:
            timeout = max(5, min(int(timeout), 120))
        except (TypeError, ValueError):
            timeout = 60
        env = os.environ.copy()
        for key in SECRET_ENV_KEYS:
            env.pop(key, None)
        with tempfile.TemporaryDirectory() as tmp:
            out_path = os.path.join(tmp, 'shell.log')
            rc, combined = run_cmd_to_file(['bash', '-lc', command], out_path, env=env, timeout=timeout)
        self.dirty_since_full_build = True
        tail = '\n'.join(combined.splitlines()[-200:])
        return f'run_shell exited with {rc}.\n{tail}'[-12000:]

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

        out_path = self.log_path
        tmp_dir = None
        if not out_path:
            tmp_dir = tempfile.TemporaryDirectory()
            out_path = os.path.join(tmp_dir.name, 'build.log')
        try:
            rc, combined = run_cmd_to_file(cmd, out_path, timeout=360)
        finally:
            if tmp_dir is not None:
                tmp_dir.cleanup()

        if task == 'full':
            mpp_files = glob.glob('patches/build/libs/patches-*.mpp')
            if rc == 0 and not mpp_files:
                self.last_full_build_passed = False
                self.dirty_since_full_build = False
                return 'Build task "full" FAILED: command exited 0 but no patches/build/libs/patches-*.mpp was produced.'
            self.last_full_build_passed = (rc == 0)
            self.dirty_since_full_build = False
        if rc == 0:
            return f'Build task "{task}" PASSED (exit 0).'
        errs = extract_errors(combined, max_chars=10000)
        return f'Build task "{task}" FAILED (exit {rc}).\n{errs}'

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
            'run_shell': lambda: self.tool_run_shell(**{k: args[k] for k in ('command', 'timeout') if k in args}),
            'run_build': lambda: self.tool_run_build(**{k: args[k] for k in ('task',) if k in args}),
        }
        fn = dispatch.get(tool)
        if not fn:
            return f'Unknown tool: {tool}'
        try:
            return fn()
        except TypeError as e:
            return f'Invalid arguments for {tool}: {e}'
        except Exception as e:  # noqa: BLE001
            return f'Tool {tool} raised {type(e).__name__}: {e}'

    def check_script_syntax(self, changes):
        for status, p in changes:
            if status == 'D' or not os.path.exists(p):
                continue
            if p.startswith('scripts/') and p.endswith('.py'):
                r = run_cmd(['python3', '-B', '-m', 'py_compile', p])
                if r.returncode != 0:
                    return f'Python syntax error in {p}:\n{(r.stderr or r.stdout).strip()}'
            elif p.startswith('scripts/') and p.endswith('.sh'):
                r = run_cmd(['bash', '-n', p])
                if r.returncode != 0:
                    return f'Shell syntax error in {p}:\n{(r.stderr or r.stdout).strip()}'
        return None

    def verify_and_record(self, summary, notes):
        after_tree = snapshot_tree()
        changes = diff_trees(self.before_tree, after_tree)
        if not changes:
            return False, 'No files were changed.'

        for _, p in changes:
            if is_harness_protected(p):
                return False, f'Harness-protected file was modified: {p}'

        syntax_err = self.check_script_syntax(changes)
        if syntax_err:
            return False, syntax_err

        stats = diff_numstat(self.before_tree, after_tree)
        total_lines = sum(a + d for a, d in stats.values())
        mode = 'pr' if os.environ.get('AI_ALWAYS_PR') == '1' else 'direct'

        gd = run_cmd(['git', 'rev-parse', '--git-dir']).stdout.strip()
        names = ', '.join(os.path.basename(p) for _, p in changes[:8])
        if len(changes) > 8:
            names += f', +{len(changes) - 8} more'
        with open(os.path.join(gd, 'ai-fixed'), 'a', encoding='utf-8') as f:
            f.write(f'{summary} [{names}]\n')
        with open(os.path.join(gd, 'ai-mode'), 'w', encoding='utf-8') as f:
            f.write(mode + '\n')

        diff_stat_out = run_cmd(['git', 'diff', '--stat', '--no-renames', self.before_tree, after_tree]).stdout.strip()
        report = [
            '## Root Cause & Fix Summary',
            summary or '(none)',
            '',
            f'- **Mode:** `{mode}`',
            f'- **Upstream commit range:** `{self.base[:7]}..{self.up[:7]}`',
            f'- **Changed lines:** {total_lines}',
            '',
            '## Changes Made',
            '```',
            diff_stat_out,
            '```',
        ]
        if notes:
            report.extend(['', '## Notes', notes])
        with open(os.path.join(gd, 'ai-report.md'), 'w', encoding='utf-8') as f:
            f.write('\n'.join(report) + '\n')

        return True, mode

    def build_prompts(self):
        rules = ''
        if os.path.exists('AGENTS.md'):
            with open('AGENTS.md', encoding='utf-8') as f:
                rules = f.read()
        system = rules + '''

## Autonomous Build-Fixer Mode (Unrestricted Repository Authority)

You are the autonomous CI fixer for `scripts/build-sync.sh`.
You have **FULL AUTHORITY** to inspect, edit, write, delete, or copy from upstream **ANY file in this
repository** (source code, `.proto` schemas, `scripts/*`, `gradle/*`, `build.gradle.kts`, manifests)
and run local shell commands, **solely to diagnose and fix whatever prevents the sync/build from
succeeding**.

### Only Hard Rules
1. Stay focused strictly on fixing the sync/build failure — do not make unrelated changes.
2. Never modify `.github/workflows/*`, `.git/*`, or `gradlew`/`gradlew.bat`, and never fake a green
   build by disabling checks or stripping out working patch features.
3. Before finishing with `"status": "fixed"`, verify `run_build("full")` passes (producing
   `patches/build/libs/patches-*.mpp`). If you modified any `scripts/*.py` or `scripts/*.sh`, verify
   syntax as well (`py_compile` / `bash -n`).

### Available Tools
Return JSON to run up to 6 actions per turn:
{"thought": "<brief reasoning>", "actions": [{"tool": "<name>", "args": {...}}]}

Tool reference:
1. `read_log`: `{"which": "build"|"sync", "tail": 200, "grep": "<optional regex>"}`
2. `list_files`: `{"path": "", "pattern": "<optional regex>", "ref": "local"|"upstream"|"base", "limit": 100}`
3. `read_file`: `{"path": "...", "ref": "local"|"upstream"|"base", "start_line": 1, "end_line": 250}`
4. `search_code`: `{"query": "<regex>", "path": "", "ref": "local"|"upstream", "limit": 60}`
5. `git_upstream`: `{"action": "log"|"diff_stat"|"diff_file"|"show_commit", "path": "", "commit": "", "limit": 20}`
6. `inspect_ci`: `{"action": "list_runs"|"failed_log", "run_id": "", "limit": 5}`
7. `edit_file`: `{"path": "...", "search": "<exact unique substring>", "replace": "<new text>"}`
8. `write_file`: `{"path": "...", "content": "<full file text>"}`
9. `copy_from_upstream`: `{"path": "...", "track_in_manifest": true}`
10. `run_sync`: `{"extra_env": {"ALL_VERSIONS": "0"|"1", "KEEP_LIBRARY": "0"|"1"}}`
11. `run_shell`: `{"command": "<local bash command>", "timeout": 60}`
12. `run_build`: `{"task": "full"|"kotlin"|"strings"}`

### When Finished
Return JSON:
{"thought": "<final reasoning>", "done": true, "status": "fixed"|"cannot_fix",
 "summary": "<concise explanation of root cause and fix>",
 "evolution_notes": "<optional notes on any script/config fixes made>"}

Output ONLY a single valid JSON object per turn. No extra prose outside JSON.
'''

        log_text = ''
        if self.log_path and os.path.exists(self.log_path):
            with open(self.log_path, encoding='utf-8', errors='replace') as f:
                log_text = f.read()
        errs = extract_errors(log_text)
        snippets = self._extract_failing_snippets(errs)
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
            f'- Budgets: max {self.max_steps} turns, max {self.max_builds} builds, max {self.max_seconds}s\n\n'
            f'## Extracted Errors\n```\n{errs or "(none)"}\n```\n\n'
            + (f'## Failing File Snippets\n{snippets}\n' if snippets else '')
            + f'## Working Tree Status (`git status --short`)\n```\n{status_short or "(clean)"}\n```\n\n'
            f'## Upstream Diff Stat (`{self.base[:7]}..{self.up[:7]}`)\n```\n{diff_stat or "(none)"}\n```\n\n'
            f'## Scripts in `scripts/`\n```\n{scripts_list}\n```\n\n'
            f'Investigate the root cause using tools, apply the cleanest fix, verify with `run_build("full")`, '
            f'and then reply with `done: true`.'
        )
        return system, user

    def _extract_failing_snippets(self, errs, max_total_chars=10000):
        cwd = os.getcwd().rstrip('/') + '/'
        by_file = {}
        order = []
        for line in errs.splitlines():
            clean = line.replace(cwd, '').strip()
            m = re.match(r'^([^\s:]+\.(?:java|kt)):(\d+):\s*error:', clean)
            if not m:
                m = re.match(r'^e:\s*(?:file://)?([^\s:]+\.(?:java|kt)):(\d+)(?::\d+)?:', clean)
            if not m:
                continue
            p = resolve_repo_path(m.group(1).replace(cwd, ''))
            ln = int(m.group(2))
            if not p or not os.path.isfile(p):
                continue
            if p not in by_file:
                if len(order) >= 2:
                    continue
                order.append(p)
                by_file[p] = []
            by_file[p].append(ln)

        blocks = []
        used = 0
        for p in order:
            with open(p, encoding='utf-8', errors='replace') as f:
                lines = f.read().splitlines()
            total = len(lines)
            err_lines = sorted(set(by_file[p]))
            if total <= 140:
                ranges = [(1, total)]
            else:
                lo = max(1, err_lines[0] - 35)
                hi = min(total, err_lines[0] + 35)
                ranges = [(lo, hi)]
                if err_lines[-1] - err_lines[0] > 70:
                    lo2 = max(hi + 1, err_lines[-1] - 20)
                    hi2 = min(total, err_lines[-1] + 20)
                    if lo2 <= hi2:
                        ranges.append((lo2, hi2))
            for s_ln, e_ln in ranges:
                numbered = '\n'.join(f'{i:5d} {lines[i - 1]}' for i in range(s_ln, e_ln + 1))
                blk = f'### {p} (lines {s_ln}-{e_ln} of {total})\n```\n{numbered}\n```\n'
                if used + len(blk) > max_total_chars:
                    break
                blocks.append(blk)
                used += len(blk)
        return '\n'.join(blocks)

    def _trim_messages(self, messages):
        def total_chars(msgs):
            return sum(len(m.get('content', '')) for m in msgs)

        while len(messages) > 4 and total_chars(messages) > self.max_context_chars:
            dropped = messages[3].get('content', '')[:300]
            messages[2:4] = [{'role': 'user', 'content': f'[Earlier turn compacted: {dropped}...]'}]
        return messages

    def run(self, client):
        start_time = time.monotonic()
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
            if time.monotonic() - start_time >= self.max_seconds:
                log(f'AI fixer: wall-clock deadline ({self.max_seconds}s) reached; rolling back')
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            self._trim_messages(messages)
            raw = client.chat(messages)
            if raw is None:
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            obj = extract_json_object(raw)
            if obj is None:
                log(f'AI fixer: invalid JSON (len={len(raw)}): {raw[:240]!r}')
                format_retries += 1
                if format_retries > 2:
                    log('AI fixer: aborted after repeated invalid JSON responses')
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
                log(f'AI fixer note: {summary}')
                if status != 'fixed':
                    log(f'AI fixer: agent reported {status}: {summary}')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1

                cur_changes = diff_trees(self.before_tree, snapshot_tree())
                syntax_err = self.check_script_syntax(cur_changes)
                if syntax_err:
                    steps += 1
                    if steps < self.max_steps:
                        messages.append({
                            'role': 'user',
                            'content': f'Script syntax check FAILED after your `done: true`:\n{syntax_err}\nPlease fix it before finishing.',
                        })
                        continue
                    log(f'AI fixer: refused: {syntax_err}')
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
                        log('AI fixer: refused because final verification build failed')
                        restore_tree(self.before_tree, self.before_index_tree)
                        return 1

                ok, detail = self.verify_and_record(summary, evo)
                if not ok:
                    log(f'AI fixer: refused: {detail}')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1
                log(f'AI fixer: verified fix accepted in mode={detail}')
                return 0

            actions = obj.get('actions')
            if not isinstance(actions, list) or not actions:
                steps += 1
                messages.append({
                    'role': 'user',
                    'content': 'Return either `actions` (non-empty list of tool calls) or `done: true`.',
                })
                continue

            thought = str(obj.get('thought') or '').replace('\n', ' ').strip()
            if thought:
                log(f'AI fixer [step {steps + 1}] thought: {thought[:240]}')

            results = []
            for idx, act in enumerate(actions[:6], start=1):
                tool_name = act.get('tool') if isinstance(act, dict) else 'invalid'
                brief_args = json.dumps(act.get('args', {}), ensure_ascii=False)[:140] if isinstance(act, dict) else ''
                res = self.execute_action(act)
                first_line = (res.splitlines()[0] if res else '(empty)')[:160]
                log(f'AI fixer [step {steps + 1}] tool {tool_name}({brief_args}) -> {first_line}')
                results.append(f'### Action {idx}: {tool_name}\n{res}')
            steps += 1
            remaining = self.max_steps - steps
            feedback = '\n\n'.join(results) + f'\n\n[Remaining turns: {remaining}, builds used: {self.builds_used}/{self.max_builds}]'
            messages.append({'role': 'user', 'content': feedback[:40000]})

        log('AI fixer: step budget exhausted without verified fix')
        restore_tree(self.before_tree, self.before_index_tree)
        return 1


def parse_args(argv):
    parser = argparse.ArgumentParser(description='Autonomous unrestricted build-fixer agent')
    parser.add_argument('base')
    parser.add_argument('up')
    parser.add_argument('log_path')
    parser.add_argument('allow_path', nargs='?', default='')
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
        log(str(e))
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

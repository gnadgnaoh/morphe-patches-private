"""Hybrid 1-2 shot stateless build-fixer agent for scripts/build-sync.sh.

    ai_fix.py <upstream_base> <upstream_now> <build_log> <allow_list>
              [--sync-log <path>] [--upstream-url <url>] [--sync-failed]

Architecture:
1. Zero-token deterministic context collector: extracts compiler/sync errors,
   snippets of failing local files, upstream diffs for those files, reverse-searched
   upstream symbol definitions (including .proto schemas), and (when relevant)
   the sync scripts themselves.
2. Compact stateless prompt (~1.5KB system prompt + focused context): AI returns a
   complete fix plan JSON (`copy_from_upstream`, `edits`, `writes`, `shell`, `resync`)
   in 1 API call (with at most 1 optional `inspect` sub-turn per round, up to 3 rounds).
3. Full repository authority solely to fix sync/build errors; only `.git/*`,
   `.github/workflows/*`, and `gradlew`/`gradlew.bat` are protected. Modified scripts
   must pass `py_compile`/`bash -n`, and the full Gradle build must pass and produce
   `patches/build/libs/patches-*.mpp`.
"""
import argparse
import glob
import json
import os
import random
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
    'scripts/ai_fix.py',
    'scripts/test_sync_and_ai.py',
    'patches/build.gradle.kts',
    'patches/src/main/kotlin/app/morphe/patches/util/resource/CheckStringResources.kt',
}
HARNESS_PREFIXES = (
    '.git/',
    '.github/workflows/',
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
PATCH_DECL_RE = re.compile(r'\b(?:patch|bytecodePatch|resourcePatch|rawResourcePatch)\s*\(')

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

NOISE_SYMBOLS = {
    'String', 'Object', 'Boolean', 'Integer', 'Long', 'Double', 'Float', 'Class',
    'List', 'Map', 'Set', 'Collection', 'Optional', 'Override', 'SuppressWarnings',
    'public', 'private', 'protected', 'static', 'final', 'void', 'return', 'import',
    'class', 'interface', 'package', 'true', 'false', 'null', 'this', 'super',
}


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


def extract_errors(log_text, max_chars=3500):
    lines = log_text.splitlines()
    cwd = os.getcwd().rstrip('/') + '/'
    picked = []
    seen_blocks = set()
    i = 0
    while i < len(lines):
        line = lines[i].replace(cwd, '')
        if re.search(r'(: error:|^e: |\bFAILURE:\b|Execution failed for task)', line):
            end = min(len(lines), i + 6)
            j = i
            blk = []
            for j in range(i, end):
                l2 = lines[j].replace(cwd, '')
                if j > i and re.search(r'(: error:|^e: |^> Task\b)', l2):
                    break
                blk.append(l2)
                if j > i and not re.match(r'^(\s+(symbol|location|required|found|reason|where):|\s*\^|\s*$|> )', l2):
                    if j >= i + 3:
                        break
            key = '\n'.join(re.sub(r'\s+', ' ', l.strip()) for l in blk if l.strip() and not l.strip().startswith('^'))
            if key and key not in seen_blocks:
                seen_blocks.add(key)
                picked.extend(blk)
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
        # Prefer GA stable models (2.5-flash, 2.5-pro, flash-latest) ahead of overloaded preview/4.x clusters.
        is_ga_preferred = i in ('gemini-2.5-flash', 'gemini-2.5-pro', 'gemini-flash-latest')
        nums = [float(n) for n in re.findall(r'\d+(?:\.\d+)?', i)[:2]] or [0]
        return (not is_ga_preferred, not re.search(r'flash|helium|hydrogen|sonnet', i), ('preview' in i or 'exp' in i), -nums[0], i)

    return sorted(ok, key=rank)[:6]


class LLMClient:
    def __init__(self):
        self.total_calls = 0
        self.prompt_tokens = 0
        self.completion_tokens = 0
        self.total_tokens = 0
        self.last_http_code = None
        self.exhausted_models = set()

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

    def _retry_after(self, err, lo=1.0, hi=20.0):
        hdrs = getattr(err, 'headers', None)
        if not hdrs:
            return None
        val = hdrs.get('Retry-After')
        if val and str(val).strip().replace('.', '', 1).isdigit():
            return max(lo, min(hi, float(val)))
        return None

    def _ask_once(self, name, messages):
        self.last_http_code = None
        http_timeout = int(os.environ.get('AI_HTTP_TIMEOUT', '120'))
        effort = os.environ.get('AI_REASONING_EFFORT', 'low').strip()
        max_tokens = int(os.environ.get('AI_MAX_TOKENS', '8192'))
        dropped = self.dropped_opts.setdefault(name, set())
        attempt = 0
        while True:
            payload = {'model': name, 'temperature': 0, 'messages': messages}
            if max_tokens > 0 and 'max_tokens' not in dropped:
                payload['max_tokens'] = max_tokens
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
                usage = resp.get('usage') or {}
                pt = int(usage.get('prompt_tokens') or 0)
                ct = int(usage.get('completion_tokens') or 0)
                tt = int(usage.get('total_tokens') or (pt + ct))
                cached = int((usage.get('prompt_tokens_details') or {}).get('cached_tokens') or 0)
                self.total_calls += 1
                self.prompt_tokens += pt
                self.completion_tokens += ct
                self.total_tokens += tt
                elapsed = time.monotonic() - t0
                cache_note = f', cached={cached}' if cached > 0 else ''
                log(f'AI fixer: answer of {name} ({elapsed:.1f}s, in={pt}, out={ct}{cache_note}, finish={finish_reason})')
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
                self.last_http_code = code
                if code == 400:
                    if effort and 'reasoning_effort' not in dropped:
                        log(f'AI fixer: {name} HTTP 400{snippet}; retrying without reasoning_effort')
                        dropped.add('reasoning_effort')
                        continue
                    if max_tokens > 0 and 'max_tokens' not in dropped:
                        log(f'AI fixer: {name} HTTP 400{snippet}; retrying without max_tokens')
                        dropped.add('max_tokens')
                        continue
                    if 'response_format' not in dropped:
                        log(f'AI fixer: {name} HTTP 400{snippet}; retrying without response_format')
                        dropped.add('response_format')
                        continue
                    log(f'AI fixer: {name} failed: {e}{snippet}')
                    return None
                if code == 429:
                    err_lower = err_body.lower()
                    quota_markers = (
                        'limit: 0', 'per_day', 'daily', 'insufficient_quota',
                        'quota exceeded', 'resource_exhausted', 'exhausted', 'billing',
                    )
                    if any(tok in err_lower for tok in quota_markers):
                        self.exhausted_models.add(name)
                        log(f'AI fixer: {name} quota exhausted (429), skipping{snippet}')
                        return None
                    if attempt == 0:
                        wait = self._retry_after(e, 5.0, 20.0) or (10.0 + random.uniform(0.5, 3.0))
                    else:
                        self.exhausted_models.add(name)
                        wait = None
                elif code in (500, 502, 503, 504):
                    if attempt < 2:
                        wait = self._retry_after(e, 1.0, 20.0) or (2.0 * (2 ** attempt) + random.uniform(0.5, 2.0))
                    else:
                        wait = None
                elif code is None:
                    wait = (2.0 + random.uniform(0.5, 1.5)) if attempt == 0 else None
                else:
                    wait = None
                log(f'AI fixer: {name} failed: {e}{snippet}' + (f', again in {wait:.1f} s' if wait else ''))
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
                    'cannot_fix': True,
                    'summary': 'Fake response list exhausted',
                })
            ans = self.fake_turns[self.fake_idx]
            self.fake_idx += 1
            self.total_calls += 1
            return ans

        quota_429_count = 0

        if self.active_model and self.active_model not in self.exhausted_models:
            ans = self._ask_once(self.active_model, messages)
            if ans is not None:
                return ans
            if self.last_http_code == 429:
                quota_429_count += 1
                if quota_429_count >= 2:
                    log('AI fixer: quota exhausted across multiple models (429); aborting fallback discovery')
                    return None

        for name in self.tried:
            if name == self.active_model or name in self.exhausted_models:
                continue
            ans = self._ask_once(name, messages)
            if ans is not None:
                self.active_model = name
                self.used_model = name
                return ans
            if self.last_http_code == 429:
                quota_429_count += 1
                if quota_429_count >= 2:
                    log('AI fixer: quota exhausted across multiple models (429); aborting fallback discovery')
                    return None

        if os.environ.get('AI_DISCOVER', '1') == '1':
            if self.discovered is None:
                self.discovered = self._newest_models()
            for name in self.discovered:
                if name == self.active_model or name in self.exhausted_models:
                    continue
                ans = self._ask_once(name, messages)
                if ans is not None:
                    if self.active_model is None:
                        log(f'::warning::AI fixer: the configured model failed, {name} answered; set AI_MODEL to it.')
                    self.active_model = name
                    self.used_model = name
                    return ans
                if self.last_http_code == 429:
                    quota_429_count += 1
                    if quota_429_count >= 2:
                        log('AI fixer: quota exhausted across multiple models (429); aborting fallback discovery')
                        return None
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

        self.max_rounds = int(os.environ.get('AI_MAX_ROUNDS', '2'))
        self.max_wall_seconds = int(os.environ.get('AI_MAX_SECONDS', '600'))
        self.skip_final_build = os.environ.get('AI_SKIP_FINAL_BUILD') == '1'

        self.last_full_build_passed = False
        self.dirty_since_full_build = True
        self.upstream_history_fetched = False

        self.before_tree = snapshot_tree()
        self.before_index_tree = run_cmd(['git', 'write-tree']).stdout.strip()

    # ---- Inspect helpers ----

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

    def tool_read_file(self, path, ref='local', start_line=1, end_line=220):
        p = resolve_repo_path(path)
        if not p:
            return f'Invalid path: {path}'
        try:
            start_line = max(1, int(start_line))
            end_line = max(start_line, int(end_line))
        except (TypeError, ValueError):
            start_line, end_line = 1, 220
        if end_line - start_line + 1 > 250:
            end_line = start_line + 249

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
        return f'[{p} @ {ref}, lines {start_line}-{min(end_line, total)} of {total}]\n{numbered}'[:8000]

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
        return out[:6000]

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
            return (run_cmd(cmd).stdout or '(no diff)')[:10000]
        if action == 'diff_file':
            if not pref:
                return 'path is required for diff_file.'
            r = run_cmd(['git', 'diff', '-U3', self.base, self.up, '--', pref])
            return (r.stdout or f'(no diff for {pref} between base and upstream)')[:8000]
        if action == 'log':
            self._ensure_upstream_history()
            cmd = ['git', 'log', '--oneline', f'-n{limit}', f'{self.base}..{self.up}']
            if pref:
                cmd.extend(['--', pref])
            r = run_cmd(cmd)
            return (r.stdout or r.stderr or '(no commits found)')[:6000]
        if action == 'show_commit':
            if not isinstance(commit, str) or not re.match(r'^[0-9A-Za-z_./^-]{4,40}$', commit) or commit.startswith('-'):
                return 'Invalid commit ref.'
            self._ensure_upstream_history()
            cmd = ['git', 'show', '--stat', '-p', commit]
            if pref:
                cmd.extend(['--', pref])
            r = run_cmd(cmd)
            return (r.stdout or r.stderr or '(empty commit)')[:8000]
        return f'Unknown git_upstream action: {action}'

    # ---- Write & Execution Tools ----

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
        return f'run_sync exited with {rc}.\n{tail}'[-12000:]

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
        return f'run_shell exited with {rc}.\n{tail}'[-10000:]

    def tool_run_build(self, task='full'):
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
        errs = extract_errors(combined, max_chars=3500)
        return f'Build task "{task}" FAILED (exit {rc}).\n{errs}'

    def run_inspect(self, item):
        if not isinstance(item, dict):
            return 'Malformed inspect item.'
        tool = item.get('tool')
        if tool == 'read_file':
            return self.tool_read_file(**{k: item[k] for k in ('path', 'ref', 'start_line', 'end_line') if k in item})
        if tool == 'search_code':
            return self.tool_search_code(**{k: item[k] for k in ('query', 'path', 'ref', 'limit') if k in item})
        if tool == 'git_upstream':
            return self.tool_git_upstream(**{k: item[k] for k in ('action', 'path', 'commit', 'limit') if k in item})
        if tool == 'list_files':
            return self.tool_list_files(**{k: item[k] for k in ('path', 'pattern', 'ref', 'limit') if k in item})
        if tool == 'run_shell':
            return self.tool_run_shell(**{k: item[k] for k in ('command', 'timeout') if k in item})
        return f'Unknown inspect tool: {tool}'

    # ---- Zero-Token Deterministic Context Collector ----

    def _parse_error_locations(self, errs):
        cwd = os.getcwd().rstrip('/') + '/'
        by_file = {}
        order = []
        for line in errs.splitlines():
            clean = line.replace(cwd, '').strip()
            m = re.match(r'^([^\s:]+\.(?:java|kt|proto)):(\d+):\s*error:', clean)
            if not m:
                m = re.match(r'^e:\s*(?:file://)?([^\s:]+\.(?:java|kt)):(\d+)(?::\d+)?:', clean)
            if not m:
                continue
            p = resolve_repo_path(m.group(1).replace(cwd, ''))
            ln = int(m.group(2))
            if not p or not os.path.isfile(p):
                continue
            if p not in by_file:
                if len(order) >= 4:
                    continue
                order.append(p)
                by_file[p] = []
            by_file[p].append(ln)
        return order, by_file

    def _collect_failing_snippets(self, errs, order, by_file, max_total_chars=5500):
        blocks = []
        used = 0
        line_idents = []
        for p in order:
            with open(p, encoding='utf-8', errors='replace') as f:
                lines = f.read().splitlines()
            total = len(lines)
            err_lines = sorted(set(by_file[p]))
            for ln in err_lines:
                if 1 <= ln <= total:
                    for ident in re.findall(r'\b[A-Z][A-Z0-9_]{3,}\b|\b[A-Z][A-Za-z0-9]{2,}\b', lines[ln - 1]):
                        if ident not in NOISE_SYMBOLS and ident not in line_idents:
                            line_idents.append(ident)
            if total <= 90:
                ranges = [(1, total)]
            else:
                lo = max(1, err_lines[0] - 20)
                hi = min(total, err_lines[0] + 20)
                ranges = [(lo, hi)]
                if err_lines[-1] - err_lines[0] > 40:
                    lo2 = max(hi + 1, err_lines[-1] - 12)
                    hi2 = min(total, err_lines[-1] + 12)
                    if lo2 <= hi2:
                        ranges.append((lo2, hi2))
            for s_ln, e_ln in ranges:
                numbered = '\n'.join(f'{i:5d} {lines[i - 1]}' for i in range(s_ln, e_ln + 1))
                blk = f'### {p} (lines {s_ln}-{e_ln} of {total})\n```\n{numbered}\n```\n'
                if used + len(blk) > max_total_chars:
                    break
                blocks.append(blk)
                used += len(blk)
        return '\n'.join(blocks), line_idents

    def _collect_upstream_file_diffs(self, order, max_total_chars=3500):
        diffs = []
        used = 0
        for p in order:
            d = run_cmd(['git', 'diff', '-U3', self.base, self.up, '--', p]).stdout.strip()
            if not d:
                continue
            chunk = f'### Upstream diff of {p} (`{self.base[:7]}..{self.up[:7]}`)\n```diff\n{d[:2200]}\n```\n'
            if used + len(chunk) > max_total_chars:
                break
            diffs.append(chunk)
            used += len(chunk)
        return '\n'.join(diffs)

    def _extract_missing_symbols(self, errs, line_idents):
        explicit_syms = []
        patterns = (
            r'symbol:\s+(?:static |variable |method |class |constructor )?(\w+)',
            r"Unresolved reference:?\s*'?(\w+)'?",
            r'constructor\s+(\w+)\.',
            r'no suitable constructor found for\s+(\w+)\(',
            r'error:\s*cannot find symbol\s*\n\s*import static [\w.]+\.(\w+);',
        )
        for pat in patterns:
            for m in re.finditer(pat, errs):
                sym = m.group(1)
                if len(sym) >= 3 and sym not in NOISE_SYMBOLS and sym not in explicit_syms:
                    explicit_syms.append(sym)

        base_syms = list(explicit_syms)
        for s in line_idents:
            if len(s) >= 3 and s not in NOISE_SYMBOLS and s not in base_syms:
                base_syms.append(s)

        expanded = {}
        for s in base_syms:
            terms = []
            candidates = [s]
            m = re.match(r'^(?:has|get|set|clear|add|mutable)([A-Z]\w*)$', s)
            if m:
                pascal = m.group(1)
                camel = pascal[0].lower() + pascal[1:]
                candidates.extend([pascal, camel])
            for c in list(candidates):
                snake = re.sub(r'([a-z0-9])([A-Z])', r'\1_\2', c).lower()
                if snake and snake != c and '_' in snake:
                    candidates.append(snake)
            for t in candidates:
                if t not in terms:
                    terms.append(t)
            expanded[s] = terms
        return base_syms, expanded, explicit_syms

    def _reverse_search_upstream(self, errs, line_idents, skip_files=None, max_diff_chars=4500, max_grep_chars=2500):
        base_syms, expanded, explicit_syms = self._extract_missing_symbols(errs, line_idents)
        if not base_syms:
            return '', '', ''

        skip_set = set(skip_files or ())
        all_terms = []
        for s in base_syms:
            for t in expanded[s]:
                if t not in all_terms:
                    all_terms.append(t)

        # 1. Search git diff BASE..UP across all code/proto/build files.
        diff_out = run_cmd([
            'git', 'diff', '-U2', self.base, self.up, '--',
            '*.proto', '*.java', '*.kt', '*.kts', '*.toml', '*.xml',
        ]).stdout
        diff_hunks = []
        matched_syms = set()
        found_upstream = set()
        if diff_out:
            chunks = re.split(r'(?m)^(?=diff --git |@@ )', diff_out)
            head = ''
            cur_file = ''
            used = 0
            for ch in chunks:
                if ch.startswith('diff --git'):
                    first_line = ch.splitlines()[0]
                    head = first_line + '\n'
                    m_file = re.match(r'^diff --git a/(.+?) b/(.+)$', first_line)
                    cur_file = m_file.group(2) if m_file else ''
                    continue
                if cur_file in skip_set:
                    continue
                if not ch.strip():
                    continue
                hits = [t for t in all_terms if re.search(r'\b' + re.escape(t) + r'\b', ch)]
                if hits:
                    entry = (head + ch) if head else ch
                    head = ''
                    if used + len(entry) > max_diff_chars:
                        break
                    diff_hunks.append(entry)
                    used += len(entry)
                    for s, terms in expanded.items():
                        if any(t in hits for t in terms):
                            matched_syms.add(s)
                            found_upstream.add(s)

        # 2. For symbols not found in BASE..UP diff, grep directly on UP tree.
        grep_lines = []
        used_g = 0
        for s in base_syms:
            if s in matched_syms:
                continue
            for t in expanded[s]:
                r = run_cmd([
                    'git', 'grep', '-n', '-F', '-C', '1', '-e', t, self.up,
                    '--', 'extensions/', 'patches/', 'gradle/',
                ])
                if r.returncode != 0 or not r.stdout.strip():
                    continue
                found_upstream.add(s)
                lines = r.stdout.splitlines()[:18]
                block = f'### Upstream matches for `{t}` (`{self.up[:7]}`)\n```\n' + '\n'.join(lines) + '\n```\n'
                if used_g + len(block) > max_grep_chars:
                    break
                grep_lines.append(block)
                used_g += len(block)
                break
            if used_g >= max_grep_chars:
                break

        # 3. Compact summary for explicit compiler missing symbols (including explicit 0-match results).
        summary_lines = []
        for s in explicit_syms[:6]:
            rl = run_cmd(['git', 'grep', '-n', '-F', '-e', s, '--', 'extensions/', 'patches/'])
            local_matches = rl.stdout.splitlines() if rl.returncode == 0 and rl.stdout.strip() else []
            local_count = len(local_matches)
            first_loc = local_matches[0].split(':', 2) if local_matches else []
            first_ref = f'{first_loc[0]}:{first_loc[1]}' if len(first_loc) >= 2 else ''
            up_note = 'found in upstream (see above)' if s in found_upstream else '0 matches in upstream'
            loc_note = f'{local_count} local match(es)' + (f' ({first_ref})' if first_ref else '')
            summary_lines.append(f'- `{s}`: {up_note}, {loc_note}')

        return ''.join(diff_hunks).strip(), '\n'.join(grep_lines).strip(), '\n'.join(summary_lines).strip()

    def _should_include_sync_scripts(self, order, round_num=1):
        if self.sync_failed:
            return True
        if round_num < 2:
            return False
        manifest_set = set()
        if os.path.exists('scripts/upstream-files.txt'):
            with open('scripts/upstream-files.txt', encoding='utf-8') as f:
                manifest_set = {l.strip() for l in f if l.strip() and not l.startswith('#')}
        for p in order:
            if is_sync_dir_path(p) or p in manifest_set or p.endswith('.proto'):
                return True
        return False

    def collect_context(self, errs, round_num, prior_notes):
        order, by_file = self._parse_error_locations(errs)
        snippets, line_idents = self._collect_failing_snippets(errs, order, by_file)
        file_diffs = self._collect_upstream_file_diffs(order)
        diff_hunks, grep_hits, search_summary = self._reverse_search_upstream(errs, line_idents, skip_files=set(order))

        parts = [
            f'## Round {round_num}/{self.max_rounds} ({"SYNC FAILED" if self.sync_failed and round_num == 1 else "BUILD FAILED"})',
            f'- Upstream base: `{self.base}` | target: `{self.up}`',
        ]
        if prior_notes:
            parts.append('\n## Previous Round Summary\n' + '\n'.join(f'- {n}' for n in prior_notes))
        parts.append(f'\n## Compiler / Build Errors\n```\n{errs or "(none)"}\n```')
        if snippets:
            parts.append(f'\n## Failing Local Files\n{snippets}')
        if file_diffs:
            parts.append(f'\n## Upstream Diffs of Failing Files\n{file_diffs}')
        if diff_hunks:
            parts.append(f'\n## Reverse-Searched Upstream Diff Hunks (symbols/protos)\n```diff\n{diff_hunks}\n```')
        if grep_hits:
            parts.append(f'\n## Reverse-Searched Upstream Symbols\n{grep_hits}')
        if search_summary:
            parts.append(f'\n## Pre-Searched Missing Symbols (already searched locally & upstream)\n{search_summary}')
        if self._should_include_sync_scripts(order, round_num):
            sync_blocks = []
            for sp, cap in (('scripts/sync_upstream.py', 5500), ('scripts/sync-upstream.sh', 2500)):
                if os.path.exists(sp):
                    with open(sp, encoding='utf-8', errors='replace') as f:
                        txt = f.read()[:cap]
                    sync_blocks.append(f'### {sp}\n```\n{txt}\n```')
            if sync_blocks:
                parts.append('\n## Local Sync Scripts\n' + '\n'.join(sync_blocks))
        status_short = run_cmd(['git', 'status', '--short']).stdout.strip()[:1000]
        if status_short:
            parts.append(f'\n## Working Tree Status\n```\n{status_short}\n```')
        return '\n'.join(parts)

    def build_system_prompt(self):
        return '''You are the autonomous CI fixer for a private Morphe patches repo (YouTube, YouTube Music, Google Photos).
Layout:
- 3 Morphe upstream patches (`gms`, `spoof`, `potoken`, `fix/proto`, `all/misc/clone` + `scripts/upstream-files.txt`) come from MorpheApp/morphe-patches via `scripts/sync-upstream.sh`.
- Xessex patches (`xsb`, `ad`, `googlephotos`, `backgroundplayback`, `miniplayer`, `audio`, `premium`, `privacy`) are own code.
- Shared settings (`scripts/upstream-adapt.txt`) are trimmed Morphe settings that both compile against.

Authority & Rules:
1. You have FULL AUTHORITY to edit/write/copy/delete ANY file (`copy_from_upstream`, `edits`, `writes`, `shell`, `resync`) solely to fix the build/sync error so `:patches:checkStringResources` + `:patches:buildAndroid -PpatchesName="Xessex"` pass and produce `patches/build/libs/patches-*.mpp`.
2. NEVER modify `.git/*`, `.github/workflows/*`, or `gradlew*`. Never fake a green build or strip working patch features. Keep `"morphe_*"`/`"xsb_*"` keys and defaults intact.
3. All failing files and missing symbols are ALREADY pre-searched locally and in upstream (including explicit 0-match results). Do NOT use inspect to re-check a symbol that already shows 0 upstream matches; return your Fix Plan JSON directly in ONE shot whenever you have enough information:
{"thought":"brief root cause","copy_from_upstream":["path/in/upstream"],"edits":[{"path":"...","search":"exact unique text","replace":"new text"}],"writes":[{"path":"...","content":"full text"}],"shell":["optional local bash command"],"resync":false,"summary":"one-sentence fix summary"}
4. ONLY if essential context is truly missing (not already in the prompt), you may make ONE `inspect` request before your Fix Plan:
{"thought":"what is missing","inspect":[{"tool":"read_file","path":"...","ref":"local|upstream|base","start_line":1,"end_line":220}]}
Inspect tools: `read_file`, `search_code` (`query,path,ref`), `git_upstream` (`action,path,commit`), `list_files` (`path,pattern,ref`), `run_shell` (`command`).
5. If unfixable, return: `{"thought":"...","cannot_fix":true,"summary":"..."}`.
Output ONLY one valid JSON object.'''

    def _apply_fix_plan(self, obj, round_num):
        applied = []
        errors = []

        for item in obj.get('copy_from_upstream') or []:
            if isinstance(item, str):
                res = self.tool_copy_from_upstream(item, track_in_manifest=True)
            elif isinstance(item, dict) and item.get('path'):
                res = self.tool_copy_from_upstream(
                    item['path'], track_in_manifest=bool(item.get('track_in_manifest', True))
                )
            else:
                res = 'Invalid copy_from_upstream entry.'
            log(f'AI fixer [round {round_num}] copy_from_upstream -> {res}')
            (errors if res.startswith(('Refused', 'Invalid', 'File ')) else applied).append(res)

        for e in obj.get('edits') or []:
            if not isinstance(e, dict):
                errors.append('Invalid edit entry.')
                continue
            path = e.get('path') or e.get('file') or ''
            res = self.tool_edit_file(path, e.get('search', ''), e.get('replace', ''))
            log(f'AI fixer [round {round_num}] edit_file({path}) -> {res}')
            (errors if not res.startswith('Edited ') else applied).append(res)

        for w in obj.get('writes') or []:
            if not isinstance(w, dict):
                errors.append('Invalid write entry.')
                continue
            path = w.get('path') or w.get('file') or ''
            res = self.tool_write_file(path, w.get('content', ''))
            log(f'AI fixer [round {round_num}] write_file({path}) -> {res}')
            (errors if not res.startswith('Wrote ') else applied).append(res)

        for cmd in obj.get('shell') or []:
            if not isinstance(cmd, str):
                errors.append('Invalid shell entry.')
                continue
            res = self.tool_run_shell(cmd)
            first = (res.splitlines()[0] if res else '(empty)')[:160]
            log(f'AI fixer [round {round_num}] run_shell({cmd[:80]}) -> {first}')
            if res.startswith('Refused') or 'exited with 0' not in first:
                errors.append(res[:500])
            else:
                applied.append(first)

        if obj.get('resync'):
            res = self.tool_run_sync()
            first = (res.splitlines()[0] if res else '(empty)')[:160]
            log(f'AI fixer [round {round_num}] run_sync -> {first}')
            if 'exited with 0' not in first:
                errors.append(res[:500])
            else:
                applied.append(first)

        return applied, errors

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

    def _load_adapt_set(self):
        if self.allow_path and os.path.exists(self.allow_path):
            with open(self.allow_path, encoding='utf-8') as f:
                return {l.strip() for l in f if l.strip() and not l.startswith('#')}
        return set()

    def check_xessex_guardrails(self, changes):
        adapt_set = self._load_adapt_set()
        for status, p in changes:
            if not is_xessex_path(p, adapt_set):
                continue
            if status == 'D' or not os.path.exists(p):
                return f'Xessex file cannot be deleted: {p}'
            before_text = git_show_text(self.before_tree, p)
            if before_text is None:
                continue
            with open(p, encoding='utf-8', errors='replace') as f:
                after_text = f.read()
            before_lines = before_text.splitlines()
            after_lines = after_text.splitlines()
            if len(before_lines) >= 20 and len(after_lines) < len(before_lines) * 0.6:
                return f'Xessex file shrunk by >40%: {p}'
            if len(PATCH_DECL_RE.findall(after_text)) < len(PATCH_DECL_RE.findall(before_text)):
                return f'Patch declaration removed from Xessex file: {p}'
        return None

    def verify_and_record(self, summary, notes, rounds_used, client, elapsed):
        after_tree = snapshot_tree()
        changes = diff_trees(self.before_tree, after_tree)
        if not changes:
            return False, 'No files were changed.'

        for _, p in changes:
            if is_harness_protected(p):
                return False, f'Harness-protected file was modified: {p}'

        xessex_err = self.check_xessex_guardrails(changes)
        if xessex_err:
            return False, xessex_err

        syntax_err = self.check_script_syntax(changes)
        if syntax_err:
            return False, syntax_err

        stats = diff_numstat(self.before_tree, after_tree)
        total_lines = sum(a + d for a, d in stats.values())
        adapt_set = self._load_adapt_set()
        touched_xessex = [p for _, p in changes if is_xessex_path(p, adapt_set)]
        if os.environ.get('AI_ALWAYS_PR') == '1' or touched_xessex:
            mode = 'pr'
        else:
            mode = 'direct'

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
            f'- **Stats:** rounds={rounds_used}, calls={client.total_calls}, '
            f'tokens={client.total_tokens} (in={client.prompt_tokens}, out={client.completion_tokens}), '
            f'elapsed={elapsed:.1f}s',
            '',
            '## Changes Made',
            '```',
            diff_stat_out,
            '```',
        ]
        if touched_xessex:
            report.insert(
                4,
                f'- **Review required (Xessex files modified):** '
                + ', '.join(f'`{p}`' for p in touched_xessex),
            )
        if notes:
            report.extend(['', '## Notes', notes])
        with open(os.path.join(gd, 'ai-report.md'), 'w', encoding='utf-8') as f:
            f.write('\n'.join(report) + '\n')

        log(
            f'AI fixer: stats: rounds={rounds_used}, calls={client.total_calls}, '
            f'tokens={client.total_tokens} (in={client.prompt_tokens}, out={client.completion_tokens}), '
            f'elapsed={elapsed:.1f}s'
        )
        return True, mode

    def run(self, client):
        start_time = time.monotonic()
        system = self.build_system_prompt()
        prior_notes = []

        cur_log = ''
        if self.log_path and os.path.exists(self.log_path):
            with open(self.log_path, encoding='utf-8', errors='replace') as f:
                cur_log = f.read()
        errs = extract_errors(cur_log)

        for round_num in range(1, self.max_rounds + 1):
            if time.monotonic() - start_time >= self.max_wall_seconds:
                log(f'AI fixer: wall-clock deadline ({self.max_wall_seconds}s) reached; rolling back')
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            user = self.collect_context(errs, round_num, prior_notes)
            if round_num == 1 and os.environ.get('AI_PROMPT_OUT'):
                with open(os.environ['AI_PROMPT_OUT'], 'w', encoding='utf-8') as f:
                    f.write(system + '\n=====\n' + user)

            messages = [
                {'role': 'system', 'content': system},
                {'role': 'user', 'content': user},
            ]

            obj = None
            inspect_used = False
            format_retries = 0
            while True:
                raw = client.chat(messages)
                if raw is None:
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1
                obj = extract_json_object(raw)
                if obj is None:
                    log(f'AI fixer: invalid JSON (len={len(raw)}): {raw[:240]!r}')
                    format_retries += 1
                    if format_retries > 1:
                        obj = None
                        break
                    messages.append({'role': 'assistant', 'content': raw})
                    messages.append({'role': 'user', 'content': 'Invalid JSON. Reply ONLY with one valid JSON object.'})
                    continue

                if obj.get('inspect') and not inspect_used:
                    inspect_used = True
                    thought = str(obj.get('thought') or '').replace('\n', ' ').strip()
                    if thought:
                        log(f'AI fixer [round {round_num}] inspect thought: {thought[:200]}')
                    insp_res = []
                    for idx, item in enumerate(obj['inspect'][:5], start=1):
                        t_name = item.get('tool') if isinstance(item, dict) else 'invalid'
                        res = self.run_inspect(item)
                        first = (res.splitlines()[0] if res else '(empty)')[:140]
                        log(f'AI fixer [round {round_num}] inspect {t_name} -> {first}')
                        insp_res.append(f'### Inspect {idx}: {t_name}\n{res}')
                    messages.append({'role': 'assistant', 'content': raw})
                    messages.append({
                        'role': 'user',
                        'content': '\n\n'.join(insp_res)[:14000] + '\n\nNow return your Fix Plan JSON.',
                    })
                    continue
                break

            if obj is None:
                prior_notes.append(f'Round {round_num} produced invalid JSON.')
                continue

            if obj.get('cannot_fix'):
                summary = str(obj.get('summary') or '(none)').strip()
                log(f'AI fixer: agent reported cannot_fix: {summary}')
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            thought = str(obj.get('thought') or '').replace('\n', ' ').strip()
            summary = str(obj.get('summary') or obj.get('note') or '(none)').strip()
            evo = str(obj.get('evolution_notes') or '').strip()
            if thought:
                log(f'AI fixer [round {round_num}] thought: {thought[:240]}')

            applied, action_errors = self._apply_fix_plan(obj, round_num)

            cur_changes = diff_trees(self.before_tree, snapshot_tree())
            for _, p in cur_changes:
                if is_harness_protected(p):
                    log(f'AI fixer: refused: harness-protected file modified ({p}); rolling back')
                    restore_tree(self.before_tree, self.before_index_tree)
                    return 1

            xessex_err = self.check_xessex_guardrails(cur_changes)
            if xessex_err:
                log(f'AI fixer: refused: {xessex_err}; rolling back')
                restore_tree(self.before_tree, self.before_index_tree)
                return 1

            syntax_err = self.check_script_syntax(cur_changes)
            if syntax_err:
                prior_notes.append(f'Round {round_num} script syntax error: {syntax_err[:400]}')
                errs = syntax_err
                continue

            if not cur_changes:
                prior_notes.append(f'Round {round_num} made no file changes (errors: {"; ".join(action_errors)[:300]}).')
                continue

            if not self.skip_final_build:
                build_res = self.tool_run_build('full')
                log(f'AI fixer [round {round_num}] build -> {build_res.splitlines()[0]}')
                if not self.last_full_build_passed:
                    errs = extract_errors(build_res) if 'FAILED' in build_res else build_res
                    err_note = f'Round {round_num} ({summary}) still failed build'
                    if action_errors:
                        err_note += f' [action errors: {"; ".join(action_errors)[:200]}]'
                    prior_notes.append(err_note)
                    continue
            elif action_errors and not applied:
                prior_notes.append(f'Round {round_num} actions failed: {"; ".join(action_errors)[:250]}')
                continue

            elapsed = time.monotonic() - start_time
            ok, detail = self.verify_and_record(summary, evo, round_num, client, elapsed)
            if not ok:
                log(f'AI fixer: refused: {detail}')
                restore_tree(self.before_tree, self.before_index_tree)
                return 1
            log(f'AI fixer: verified fix accepted in mode={detail}')
            return 0

        log(f'AI fixer: exhausted {self.max_rounds} rounds without passing build; rolling back')
        restore_tree(self.before_tree, self.before_index_tree)
        return 1


def parse_args(argv):
    parser = argparse.ArgumentParser(description='Hybrid 1-2 shot stateless build-fixer agent')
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

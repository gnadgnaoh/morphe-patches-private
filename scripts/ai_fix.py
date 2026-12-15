"""Asks an AI model to fix a sync build.

    ai_fix.py <upstream base> <upstream now> <build log> <allow list> [own]

Without "own": the shared settings files of the allow list (scripts/upstream-adapt.txt), following
upstream's changes of the same files.
With "own": the allow list is a list of Xessex files that no longer compile (made by
scripts/build-sync.sh); the model only adapts them to the changed API (of the Morphe library or of
the 3 synced patches), keeping what they do, and gets upstream's changes of the same calls as an
example, never the upstream file of the same path.

Called by scripts/build-sync.sh when its own adaptations (merge3.py edits, add_missing.py) are not
enough. Off unless the repository has the secret AI_API_KEY and the variables AI_API_URL (an
OpenAI-compatible chat completions URL) and AI_MODEL; see AGENTS.md, "AI fixer".

The model gets AGENTS.md (the rules), the compiler errors, the listed files the errors involve
(numbered) and upstream's changes of them, and answers with search/replace edits in JSON. An edit is
applied only to a file of the allow list, only when its search text occurs exactly once; anything
else is refused. The build then decides: nothing is released unless it passes.
Exit 0 when an edit was applied, 1 otherwise. AI_FAKE_RESPONSE=<file> replays an answer (tests).
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.request

base, up, log_path, allow_path = sys.argv[1:5]
OWN = len(sys.argv) > 5 and sys.argv[5] == 'own'
allowed = [l.strip() for l in open(allow_path) if l.strip() and not l.startswith('#')]
MAX = int(os.environ.get('AI_MAX_CHARS', '120000'))


def git_show(ref, path):
    r = subprocess.run(['git', 'show', f'{ref}:{path}'], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else None


log = open(log_path, encoding='utf-8', errors='ignore').read()
errors = '\n'.join(l.replace(os.getcwd() + '/', '') for l in log.splitlines()
                   if re.search(r'(: error:|^e: )', l) or re.match(r'\s+(symbol|location|required|found|reason):', l))[:20000]
if not errors.strip():
    print('AI fixer: no compiler errors in the log')
    sys.exit(1)

# The listed files the errors involve: named as the file of an error, or by class name in the errors.
involved = list(allowed) if OWN else []
for p in ([] if OWN else allowed):
    stem = os.path.basename(p).rsplit('.', 1)[0]
    if p in errors or re.search(r'\b%s\b' % re.escape(stem), errors):
        involved.append(p)
if not involved:
    print('AI fixer: the errors involve no file it may change')
    sys.exit(1)

parts = [f'## Compiler errors\n```\n{errors}\n```\n']
if OWN:
    for p in involved:
        cur = open(p, encoding='utf-8').read()
        numbered = ''.join(f'{i + 1:5} {l}' for i, l in enumerate(cur.splitlines(True)))
        parts.append(f'## {p} (Xessex file of this repository, may be changed)\n```\n{numbered}\n```\n')
    libs = subprocess.run(['git', 'diff', 'HEAD', '--', 'gradle/libs.versions.toml'],
                          capture_output=True, text=True).stdout
    if libs:
        parts.append(f'## Library versions changed by this sync\n```diff\n{libs[:5000]}\n```\n')
    # Upstream's changes of code using the same names: how the API change was handled there.
    names = set(re.findall(r'symbol:\s+\w+\s+(\w+)', errors))
    names |= set(re.findall(r"Unresolved reference:?\s*'?(\w+)", errors))
    names |= set(re.findall(r'(?:constructor|method)\s+(\w+)', errors))
    names |= set(re.findall(r'for (\w+)\(', errors))
    names = {n for n in names if len(n) > 2}
    if names:
        d = subprocess.run(['git', 'diff', '-U2', base, up, '--', '*.java', '*.kt'],
                           capture_output=True, text=True).stdout
        hunks, keep = re.split(r'(?m)^(?=diff --git |@@ )', d), []
        head = ''
        for h in hunks:
            if h.startswith('diff --git'):
                head = h.splitlines()[0] + '\n'
            elif any(re.search(r'\b%s\b' % re.escape(n), h) for n in names):
                keep.append(head + h)
        if keep:
            parts.append('## Upstream changes of code using the same names since the last sync '
                         '(examples of the API change only; never copy their features)\n```diff\n'
                         + ''.join(keep)[:40000] + '\n```\n')
else:
    for p in involved:
        cur = open(p, encoding='utf-8').read()
        numbered = ''.join(f'{i + 1:5} {l}' for i, l in enumerate(cur.splitlines(True)))
        parts.append(f'## {p} (this repository, may be changed)\n```\n{numbered}\n```\n')
        b, t = git_show(base, p), git_show(up, p)
        if b is not None and t is not None and b != t:
            with tempfile.TemporaryDirectory() as tmp:
                open(f'{tmp}/a', 'w').write(b)
                open(f'{tmp}/b', 'w').write(t)
                d = subprocess.run(['git', 'diff', '--no-index', '-U3', f'{tmp}/a', f'{tmp}/b'],
                                   capture_output=True, text=True).stdout
            parts.append(f'## Upstream change of {p} since the last sync (for reference)\n```diff\n{d[:30000]}\n```\n')
        if t is not None:
            parts.append(f'## Upstream version of {p} now (for reference, do not copy features)\n```\n{t[:40000]}\n```\n')
user = ''.join(parts)
if len(user) > MAX:
    user = user[:MAX] + '\n[cut]\n'

rules = open('AGENTS.md', encoding='utf-8').read()
task = ('''
You are the AI fixer of scripts/build-sync.sh, for the Xessex files (see "Xessex files" in the rules).
The Morphe library or the 3 synced patches changed an API these files use. Adapt each failing call to
the new API, as upstream did in the examples, keeping what the code does. Never copy Morphe patch
code or features, never remove a feature or a setting, keep keys and defaults. Change only these files:
''' if OWN else '''
You are the AI fixer of scripts/build-sync.sh. Fix the compiler errors by changing only these files:
''')
system = rules + '\n' + task + '\n'.join(f'- {p}' for p in allowed) + '''

Answer with one JSON object and nothing else:
{"edits": [{"file": "<path from the list>", "search": "<exact text of the current file, unique>",
            "replace": "<new text>"}], "note": "<one sentence: what and why>"}
Keep edits minimal. Copy exact text for "search", including indentation. If you cannot fix it
within these rules, answer {"edits": [], "note": "<why>"}.
'''

if os.environ.get('AI_PROMPT_OUT'):  # tests: the prompt as sent
    open(os.environ['AI_PROMPT_OUT'], 'w').write(system + '\n=====\n' + user)
fake = os.environ.get('AI_FAKE_RESPONSE')
if fake:
    content = open(fake, encoding='utf-8').read()
else:
    key, url, model = os.environ.get('AI_API_KEY'), os.environ.get('AI_API_URL'), os.environ.get('AI_MODEL')
    if not (key and url and model):
        print('AI fixer: off (AI_API_KEY, AI_API_URL or AI_MODEL not set)')
        sys.exit(1)
    # AI_MODEL may list several models, comma separated: the next one is tried when one fails
    # (for example no quota for a Pro model on a free key).
    def ask(name):
        body = json.dumps({'model': name, 'temperature': 0,
                           'messages': [{'role': 'system', 'content': system}, {'role': 'user', 'content': user}]})
        req = urllib.request.Request(url, data=body.encode(), method='POST', headers={
            'Content-Type': 'application/json', 'Authorization': f'Bearer {key}'})
        # A busy or rate-limited provider (429, 5xx, timeout) is asked again, twice, after a pause;
        # any other failure (404: no such model) goes on to the next model at once.
        for wait in (30, 90, None):
            try:
                with urllib.request.urlopen(req, timeout=300) as r:
                    answer = json.load(r)['choices'][0]['message']['content']
                print(f'AI fixer: answer of {name}')
                return answer
            except Exception as e:  # noqa: BLE001 - any failure only means no AI fix with this model
                code = getattr(e, 'code', None)
                transient = code in (429, 500, 502, 503, 504) or code is None
                print(f'AI fixer: {name} failed: {e}' + (f', again in {wait} s' if transient and wait else ''))
                if not transient or wait is None:
                    return None
                time.sleep(wait)

    def newest_models(tried):
        """The provider's newest chat models, when the configured ones fail (a preview model is
        retired, a free quota ends): GET <url without /chat/completions>/models."""
        try:
            req = urllib.request.Request(url.rsplit('/chat/completions', 1)[0] + '/models',
                                         headers={'Authorization': f'Bearer {key}', 'x-api-key': key,
                                                  'anthropic-version': '2023-06-01'})
            with urllib.request.urlopen(req, timeout=60) as r:
                ids = [m.get('id', '') for m in json.load(r).get('data', [])]
        except Exception as e:  # noqa: BLE001
            print(f'AI fixer: cannot list the models: {e}')
            return []
        ids = [i.split('/', 1)[1] if i.startswith('models/') else i for i in ids]
        skip = re.compile(r'embed|image|tts|audio|live|vision|robotics|learnlm|gemma|aqa|imagen|veo|lite|nano|computer')
        ok = [i for i in ids if re.match(r'(gemini|claude)', i) and not skip.search(i) and i not in tried]

        def rank(i):
            nums = [float(n) for n in re.findall(r'\d+(?:\.\d+)?', i)[:2]] or [0]
            # Stable names before previews; then the newest version; Flash/Sonnet first (free quota).
            return (('preview' in i or 'exp' in i), -nums[0], not re.search(r'flash|sonnet|hydrogen', i), i)
        return sorted(ok, key=rank)[:5]

    content = None
    tried = [m.strip() for m in model.split(',') if m.strip()]
    for name in tried:
        content = ask(name)
        if content is not None:
            break
    if content is None and os.environ.get('AI_DISCOVER', '1') == '1':
        for name in newest_models(tried):
            content = ask(name)
            if content is not None:
                print(f'::warning::AI fixer: the configured model failed, {name} answered; set AI_MODEL to it.')
                break
    if content is None:
        sys.exit(1)

m = re.search(r'\{.*\}', content, re.S)
try:
    answer = json.loads(m.group(0)) if m else {}
except json.JSONDecodeError:
    answer = {}
print(f"AI fixer note: {answer.get('note', '(none)')}")
# A fix of the shared settings is small: a larger answer is refused whole (AI_MAX_LINES, default 80).
max_lines = int(os.environ.get('AI_MAX_LINES', '80'))
size = sum(max(e.get('search', '').count('\n'), e.get('replace', '').count('\n')) + 1
           for e in answer.get('edits', []) if isinstance(e, dict))
if size > max_lines:
    print(f'AI fixer: refused, the answer changes about {size} lines (limit {max_lines})')
    sys.exit(1)
applied = 0
for e in answer.get('edits', []):
    p, s, r = e.get('file'), e.get('search'), e.get('replace')
    if p not in allowed or not isinstance(s, str) or not isinstance(r, str) or not s:
        print(f'AI fixer: refused edit of {p} (not allowed or malformed)')
        continue
    cur = open(p, encoding='utf-8').read()
    if cur.count(s) != 1:
        print(f'AI fixer: refused edit of {p} (search text found {cur.count(s)} times)')
        continue
    open(p, 'w', encoding='utf-8').write(cur.replace(s, r, 1))
    applied += 1
    print(f'AI fixer: edited {p}')
if applied:
    # Marks the result, so that the commit says an AI changed code (scripts/build-sync.sh).
    gd = subprocess.run(['git', 'rev-parse', '--git-dir'], capture_output=True, text=True).stdout.strip()
    files = sorted({e.get('file') for e in answer.get('edits', []) if isinstance(e, dict) and e.get('file')})
    open(os.path.join(gd, 'ai-fixed'), 'a').write(f"{answer.get('note', '')} [{', '.join(os.path.basename(f) for f in files)}]\n")
sys.exit(0 if applied else 1)

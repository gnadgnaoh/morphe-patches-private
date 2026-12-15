"""Asks an AI model to fix a sync build, in the shared settings files only.

    ai_fix.py <upstream base> <upstream now> <build log> <allow list>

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
import urllib.request

base, up, log_path, allow_path = sys.argv[1:5]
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
involved = []
for p in allowed:
    stem = os.path.basename(p).rsplit('.', 1)[0]
    if p in errors or re.search(r'\b%s\b' % re.escape(stem), errors):
        involved.append(p)
if not involved:
    print('AI fixer: the errors involve no file it may change')
    sys.exit(1)

parts = [f'## Compiler errors\n```\n{errors}\n```\n']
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
system = rules + '''

You are the AI fixer of scripts/build-sync.sh. Fix the compiler errors by changing only these files:
''' + '\n'.join(f'- {p}' for p in allowed) + '''

Answer with one JSON object and nothing else:
{"edits": [{"file": "<path from the list>", "search": "<exact text of the current file, unique>",
            "replace": "<new text>"}], "note": "<one sentence: what and why>"}
Keep edits minimal. Copy exact text for "search", including indentation. If you cannot fix it
within these rules, answer {"edits": [], "note": "<why>"}.
'''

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
    content = None
    for name in [m.strip() for m in model.split(',') if m.strip()]:
        body = json.dumps({'model': name, 'temperature': 0,
                           'messages': [{'role': 'system', 'content': system}, {'role': 'user', 'content': user}]})
        req = urllib.request.Request(url, data=body.encode(), method='POST', headers={
            'Content-Type': 'application/json', 'Authorization': f'Bearer {key}'})
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                content = json.load(r)['choices'][0]['message']['content']
            print(f'AI fixer: answer of {name}')
            break
        except Exception as e:  # noqa: BLE001 - any failure only means no AI fix with this model
            print(f'AI fixer: {name} failed: {e}')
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
    open(os.path.join(gd, 'ai-fixed'), 'a').write(f"{answer.get('note', '')}\n")
sys.exit(0 if applied else 1)

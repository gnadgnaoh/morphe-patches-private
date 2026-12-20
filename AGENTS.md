# Instructions for AI agents (Copilot, Claude, Gemini, the AI fixer of the sync build)

Read README.md for the whole picture. This file holds the rules for changing code, and what to do
when a sync with upstream Morphe does not build. It is also the system prompt of `scripts/ai_fix.py`.

## What this repository is

A private Morphe patches bundle (`.mpp`) for YouTube, YouTube Music and Google Photos.
Two kinds of code live here, and they must never be mixed:

1. **The 3 Morphe patches** – GmsCore support, Spoof video streams, PoToken – copied from
   https://github.com/MorpheApp/morphe-patches (branch `dev`) by `scripts/sync-upstream.sh`, with
   every file they use (folders `gms`, `spoof`, `potoken`, `fix/proto`, `clone` and the files of
   `scripts/upstream-files.txt`). **Never edit these files by hand**: the next sync overwrites them.
   They must stay identical to upstream (except the few edits step 5 of `sync-upstream.sh` re-applies).
2. **The Xessex patches**, written here: SponsorBlock (`*/layout/sponsorblock/`, `extensions/.../xsb/`),
   Hide ads (`*/ad/`), background playback, miniplayer, exclusive audio, Hide Premium, Sanitize
   sharing links, Google Photos (`googlephotos/`), helpers in `shared/misc/xessex/`. Some have the same
   path as a Morphe file, but the code is different. **Never copy Morphe code into them**, never
   "update" them from upstream. A sync changes them only when they no longer compile because an API
   they call changed (see "Xessex files" below).

Between the two: **the shared settings files** of `scripts/upstream-adapt.txt` – Morphe's settings
classes and screens, trimmed here to SponsorBlock + Advanced (spoof, PoToken, GmsCore). The 3 Morphe
patches compile against them (for example `SharedYouTubeSettings.SPOOF_VIDEO_STREAMS_*`,
`BaseSettings`, `PreferenceScreen.MISC`), and the Xessex SponsorBlock settings live in some of them.
A sync changes them only as far as the build needs.

## How a sync builds (`scripts/build-sync.sh`, run by `.github/workflows/build.yml`)

1. `sync-upstream.sh` (via `scripts/sync_upstream.py`) copies the 3 patches, transitive `.kt`/`.java`
   and `.proto` dependencies (`player_response.proto`, `response_context.proto`, etc., even when
   already present locally), and updates `scripts/upstream-files.txt`; `scripts/upstream-base` holds
   the upstream commit of the last sync.
2. Build. If it fails, the shared settings files are adapted deterministically, then build again:
   - `scripts/merge3.py edits`: upstream's one-line changes since the last sync (renamed calls,
     changed arguments) with their imports;
   - `scripts/add_missing.py`: a declaration the compiler misses (a new setting of the 3 patches) is
     copied from upstream; a missing class that upstream has as its own file is taken whole;
   - `scripts/ai_fix.py` (this file is its system prompt): when deterministic adaptation is not enough
     (or `sync-upstream.sh` itself fails), a bounded autonomous tool-using agent inspects full
     build/sync logs, local files, scripts, Morphe upstream code/diffs/commits, and CI runs, applies
     fixes, and runs Gradle to verify the build passes before returning.
3. Fallbacks: upstream build versions; the library versions of this repository; the newest upstream
   commit since the last sync that builds. Nothing is released unless the build passes.

## Rules for fixing a sync build

- Prefer fixing shared settings files listed in `scripts/upstream-adapt.txt` (Tier 1) or copying missing
  upstream dependencies (`.java`, `.kt`, `.proto`) via `copy_from_upstream` (Tier 1).
- Do what upstream did to its own copy of the same file (its diff is given): same names, same
  constructor arguments, same imports. Prefer the smallest change that compiles.
- When the 3 patches use a setting, method or constant that the trimmed file lacks, add **only that
  declaration**, copied from the upstream file, in the same section; add the imports it needs.
- Do not re-add settings, screens or features that were trimmed (Ask Music, Lyrics, DeArrow,
  Discord, custom branding, theme colors, …) unless the compiler needs them for the 3 patches.
- Keep every Xessex line (SponsorBlock settings and screens) as it is.
- Keep the keys (`"morphe_…"` strings) and default values as upstream has them: users' saved
  settings use the keys.
- Never disable, delete or comment out code of the 3 patches to make it compile.

## Xessex files

When compiler errors hit a Xessex file, the Morphe library or the 3 synced patches changed an API that
file uses (a renamed class or method, new constructor arguments, a moved package, a fingerprint API
change). Then:
- Change only the failing lines and the imports they need.
- Adapt each call to the new API, the way upstream changed its own calls of the same API; the result
  must do exactly what the old code did.
- Never copy code, features or settings of Morphe patches into a Xessex file, never "improve" or
  reformat it, never remove a feature, a setting, a check or a patch declaration to make it compile.
- Keep keys (`"xsb_…"`, `"morphe_…"`), default values and texts as they are.
- If the fix needs more than adapting calls, stop with `status: "cannot_fix"`.

## Full-authority build fixer (`scripts/ai_fix.py`)

When deterministic adaptation (Level 1) and deterministic version-bump sync (Level 2 when upstream
changed `gradle/libs.versions.toml`, `build.gradle.kts`, or `gradle/wrapper`) fail, or when
`sync-upstream.sh` itself fails, `scripts/ai_fix.py` runs as a **hybrid 1–2 shot stateless agent**
(`AI_MAX_ROUNDS=2`, `AI_MAX_TOKENS=2048`, `AI_REASONING_EFFORT=low`, `AI_MAX_SECONDS=600`).
It pre-collects errors, failing file snippets, upstream diffs (deduplicated against reverse-search
hunks), and symbol/proto matches with zero API tokens, omitting sync scripts on Round 1 unless
`sync-upstream.sh` failed. It may edit/write any source file, `.proto` schema, `scripts/*` file,
or Gradle config and run local shell commands via `run_shell`. Verified fixes that touch only
non-Xessex code commit directly to `main` (`ai-mode = "direct"`). Any fix that touches a **Xessex**
file automatically routes to `ai-mode = "pr"` and opens a Pull Request for review instead of pushing
directly to `main` (enforced in both `build.yml` and `ai-heal.yml`), while keeping all Xessex
anti-delete / anti-shrink / anti-patch-removal guardrails. Setting `AI_ALWAYS_PR=1` forces PR mode
for all edits.

For non-sync `Build patches` failures on `main` (and manual deep healing via `workflow_dispatch`),
`.github/workflows/ai-heal.yml` runs automatically with `AI_MAX_ROUNDS=3` and configurable
`reasoning_effort` (default `medium`), publishing releases in the standard `v<base>-x<timestamp>`
format expected by `revanced-magisk-module-private`.

## Examples of past fixes

- 2026-12-15, library 2.5.0-dev.3: the `Setting` constructors replaced the boolean
  `includeWithImportExport` with the enum `Setting.ImportExport`. In `SharedYouTubeSettings.java`,
  `new BooleanSetting("morphe_settings_initialized", FALSE, false, false)` became
  `new BooleanSetting("morphe_settings_initialized", FALSE, false, ImportExport.EXCLUDE)` (13 lines),
  plus `import static app.morphe.extension.shared.settings.Setting.ImportExport;`.
- A new Spoof video streams setting (`SPOOF_VIDEO_STREAMS_PLAYER_JS_QUACK`) used by the synced code
  and missing here: its one declaration line is copied from upstream `SharedYouTubeSettings.java`.
- 2026-12-16, upstream `8a71666`: `StreamingDataRequest.java` used `PlaybackStartConfig` from
  `player_response.proto`, which was not tracked in `scripts/upstream-files.txt`. `sync_upstream.py`
  now indexes and updates `.proto` dependencies automatically.

## Building

```
./gradlew :patches:checkStringResources --no-daemon
./gradlew :patches:buildAndroid -PpatchesName="Xessex" --no-daemon
```
Java errors look like `path/File.java:25: error: …`, Kotlin ones like `e: file:///path/File.kt:12:5 …`.

## AI fixer setup

`scripts/ai_fix.py` calls any OpenAI-compatible chat completions API in a token-efficient hybrid
1–2 shot stateless JSON loop (with at most 1 optional `inspect` sub-turn per round).
Pre-loaded context is tightly capped and deduplicated for free-tier API quotas; sync scripts are
omitted on Round 1 of normal compile errors and only attached when `sync-upstream.sh` fails or on
Round 2+. `max_tokens` defaults to `2048` (`AI_MAX_TOKENS`) and `reasoning_effort` to `low`
(`AI_REASONING_EFFORT`), both auto-dropped on HTTP 400 if a provider rejects them.
It runs only when the repository has (Settings → Secrets and variables → Actions):
- secret `AI_API_KEY` – the API key;
- variable (or secret) `AI_API_URL` – for example `https://generativelanguage.googleapis.com/v1beta/openai/chat/completions`
  (Google Gemini) or `https://api.anthropic.com/v1/chat/completions` (Anthropic);
- variable (or secret) `AI_MODEL` – a model name of that provider, or several separated by commas, tried in order
  (here: `gemini-4-hydrogen,gemini-3.5-flash`).
Without them the level is skipped and the other levels work as before.
Transient errors retry quickly (`15s` once on HTTP `429`, `5s`/`15s` on `5xx`, `5s` on timeouts)
and fail fast on quota-exhausted 429s before moving to the next model; when every configured model
fails, `_newest_models()` prefers flash/helium/hydrogen/sonnet models (`GET …/models`) and warns
which one answered.

Workflow dispatch also provides `force_ai` (`FORCE_AI=1`) to bypass `scripts/upstream-stuck` and
existing AI PR branch checks. If `AI_ALWAYS_PR=1` is set, verified fixes open a PR on `ai/fix-*`
instead of committing to `main` (requires **Allow GitHub Actions to create and approve pull requests**
under Settings → Actions → General).

Verification & boundaries (enforced deterministically in Python):
- Self-integrity & harness files (`.git/*`, `.github/workflows/*`, `gradlew`/`gradlew.bat`,
  `scripts/ai_fix.py`, `scripts/test_sync_and_ai.py`, `patches/build.gradle.kts`,
  `CheckStringResources.kt`) are protected from modification; `run_shell` strips secret env vars
  and blocks remote pushes.
- Xessex files cannot be deleted, shrunk by >40% (for files >= 20 lines), or lose patch declarations
  (`patch(...)`, `bytecodePatch(...)`, `resourcePatch(...)`, `rawResourcePatch(...)`). Any edit
  touching a Xessex file automatically routes to `mode = "pr"` so a Pull Request is opened for
  human review in both `build.yml` and `ai-heal.yml` (never pushed directly to `main`).
- Any modified `scripts/*.py` or `scripts/*.sh` must pass `py_compile` / `bash -n`.
- The full Gradle build (`:patches:checkStringResources` + `:patches:buildAndroid`) must pass on the
  exact final tree and produce `patches/build/libs/patches-*.mpp`; otherwise all edits are rolled back.
- Commits with an AI edit end with "(AI fix)" and show a warning with the summary.

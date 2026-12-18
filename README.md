# Xessex patches (private)

Patches for YouTube, YouTube Music and Google Photos, built as a Morphe patches file (`.mpp`).
This file is written so any person or AI tool can maintain the repo without prior context.
AI agents: read `AGENTS.md` first (what may be changed, how to fix a sync build).

## What is in the bundle

| Patch | Apps | Origin |
|---|---|---|
| Hide ads | YouTube, Music | Xessex (own code) |
| Remove background playback restrictions | YouTube, Music | Xessex |
| Sanitize sharing links | YouTube, Music | Xessex |
| SponsorBlock | YouTube, Music | Xessex |
| Enable forced miniplayer, Hide Premium promotions, Enable exclusive audio playback | Music | Xessex |
| GmsCore support, Spoof video streams, PoToken | YouTube, Music | Morphe upstream |
| GmsCore support (Morphe MicroG, keeps the account after a force close) | Google Photos | De-Vanced, ported; uses the Morphe GmsCore constants |
| Spoof features (Pixel XL: unlimited storage, Pixel features) | Google Photos | Xessex module, ported |
| Enable DCIM folders backup control (off by default, not used by the APK repo) | Google Photos | Xessex module, ported |

The Morphe settings screen only has two entries: SponsorBlock and Advanced (spoof, PoToken, GmsCore).

## Layout

- `patches/src/main/kotlin/app/morphe/patches/` – patch code (Kotlin, runs at patch time).
  - `shared/misc/xessex/` – helpers used by the Xessex patches.
  - `{youtube,music}/misc/{gms,spoof}`, `shared/misc/{gms,spoof,potoken}` – the 3 Morphe patches.
  - `googlephotos/` – the Photos patches (own code, never synced): `misc/gms` (MicroG, package
    `app.morphe.android.apps.photos`), `misc/login` (account kept after a force close; uses obfuscated
    method names `o`/`p`, the first thing to check if Photos logs out again), `misc/features`,
    `misc/backup`, `shared/Constants.kt`.
- `extensions/` – Java code injected into the app (runs on the phone).
  - `shared-youtube/.../shared/xsb/` – SponsorBlock UI and logic.
  - `googlephotos/` – `SpoofFeaturesPatch.java` (Build values and device tier for Photos).
- `patches/src/main/resources/addresources/` – strings (English and Vietnamese only).
- `scripts/sync-upstream.sh` – copies the 3 Morphe patches from upstream.

## Build

Needs JDK 17 and the Android SDK (CI has both).

```
./gradlew :patches:checkStringResources
./gradlew :patches:buildAndroid -PpatchesName="Xessex"
# output: patches/build/libs/patches-<version>.mpp
```

`./gradlew :patches:compileKotlin` works without the Android SDK; the Java extensions need it.

## Automation (no manual work needed)

Two workflows in `.github/workflows/`:

- `check.yml` – every 6 hours at :05 UTC, dispatched by the Cloudflare Worker (or manually). Runs `scripts/sync-upstream.sh` against
  `https://github.com/MorpheApp/morphe-patches` branch `dev`. If ANY file of the 3 Morphe
  patches changed, it calls `build.yml`; otherwise it stops (no build, no release).
- `build.yml` – builds the `.mpp`. Runs when `check.yml` calls it, on every push or pull request
  to `main`, or manually (tick "sync" to take upstream first, and "force_ai" to bypass
  `scripts/upstream-stuck` / existing AI PR checks). When called for a sync, it runs
  `scripts/build-sync.sh` (below) and commits to `main` only after the build passes (or opens a
  Tier 2 PR if the AI agent modified sync/build scripts). On non-PR builds, it publishes a release
  `v<version>-x<UTC date and time>` with the `.mpp`, keeping the last 3.

The APK repo (`revanced-magisk-module-private`) has the same split:
`check.yml` (every hour at :23) looks for a new `.mpp` release here and for new app versions on
Google Play, commits the new `.mpp` into `xessex/`, then calls its `build.yml`,
which builds the APKs and releases them. It needs the secret `PATCHES_TOKEN`
(a GitHub token with Contents: Read on this repo).

GitHub's `schedule` events barely arrive (platform-wide problem since November 2026), so no
workflow has a `schedule`: a Cloudflare Worker `gh-dispatch` dispatches both repositories'
`check.yml` (and the APK repo's `sync-upstream.yml`); see `xessex/README.md` in the APK repo for
its details. If the Worker stops (token expired), nothing runs by itself; manual runs still work.

If a build fails, GitHub emails the owner and nothing is released; the previous release stays.

## What the sync takes

- Every file of the patch folders (`gms`, `spoof`, `potoken`, `fix/proto`, `clone`, and their extension folders).
- Every file of `scripts/upstream-files.txt`: what those patches use elsewhere (helpers, fingerprints,
  extension classes, `.proto` schemas). Files deleted upstream are deleted.
- New upstream files (`.kt`/`.java`) and `.proto` dependencies (including transitive `.proto` imports,
  even when the `.proto` file already exists locally) used by the synced code, repeated until nothing
  more is needed; they are added to `scripts/upstream-files.txt`. Other new files are skipped.
- Strings of the patches in English and Vietnamese, and new strings the synced code uses. Only these two
  languages are kept in `addresources` (`values`, `values-vi-rVN`); other languages fall back to English.
- Not synced: `youtube/shared/Constants.kt` and `music/shared/Constants.kt` are own files without the
  lists of app versions (the APK repo builds the Google Play version with `-f` and falls back to a lower
  one when a patch fails), so new upstream versions never start a build.
- The versions of the Morphe patcher libraries in `gradle/libs.versions.toml`.

### Own files and upstream changes (`scripts/build-sync.sh`)

Only the 3 Morphe patches are taken from upstream. The Xessex patches (SponsorBlock, ads, background
playback, miniplayer, audio, Photos, …) are written here and never get Morphe code, even where their
files have the same path as a Morphe file. Of the own files, only the shared settings files listed in
`scripts/upstream-adapt.txt` (trimmed copies the 3 patches compile against) are adapted automatically
by deterministic scripts:

- `scripts/merge3.py edits`: upstream's one-line edits in place since the last sync
  (`scripts/upstream-base`), with their imports: renamed calls, new arguments.
- `scripts/add_missing.py`: a declaration the compiler misses ("cannot find symbol",
  "Unresolved reference"), for example a new setting of Spoof video streams, copied from upstream;
  a missing class that upstream has as a file of its own (the enum of a new setting) is taken whole.
- `scripts/ai_fix.py` (level 1 only, when `AI_API_KEY` is configured, see `AGENTS.md`): an autonomous
  tool-using AI agent runs when deterministic scripts find nothing to do or when `sync-upstream.sh`
  fails. It inspects logs, files, scripts, Morphe upstream commits/diffs, and CI runs, fixes the root
  cause, and verifies a full Gradle build passes before finishing.
  - **Tier 1 (`direct`)**: small fixes strictly within `scripts/upstream-adapt.txt`, Xessex files
    (API adaptations only), or verbatim upstream files + `scripts/upstream-files.txt` commit to `main`
    with "(AI fix)".
  - **Tier 2 (`pr`)**: changes to sync/build scripts (`sync_upstream.py`, `build-sync.sh`, etc.),
    build configs, or larger changes are pushed to branch `ai/fix-<short_sha>` and opened as a Pull
    Request for review (enable **Settings → Actions → General → Allow GitHub Actions to create and
    approve pull requests** for automatic PR creation).

Each deterministic attempt builds up to 6 times, adapting between builds. The first level that builds wins:

1. upstream with its Morphe library versions;
2. upstream with all its build versions (Kotlin, Android Gradle plugin, Gradle wrapper);
3. upstream with the library versions of this repository kept (`upstream-base` does not move);
4. the newest upstream commit since the last sync that builds (binary search, at most 5 tries):
   fixes made before a breaking upstream change still arrive.

The commit says which level it took ("… (library kept)", "… (newest commit that builds)").
When nothing since the last sync builds, the upstream commit is written to `scripts/upstream-stuck`
(commit "Upstream does not build yet…"), nothing is released, that run fails once (GitHub emails the
owner), and later runs skip that commit quietly until upstream moves on; then everything is tried
again by itself. Only if that repeats for days is a manual fix needed: read the compile error, change
the own file the way upstream changed its copy, commit with `[skip ci]`, run `check.yml`.

Tested on copies of real upstream history: the library change of 2026-12-15 (`includeWithImportExport`
→ `ImportExport`, adapted by edits), a missing Spoof video streams setting (copied), level 3 (built with
the old library) and level 4 (found the newest buildable commit of 16).

## Switching the upstream source

```
scripts/sync-upstream.sh <git URL> <branch or tag>
```

Change the default URL/branch at the top of the script to make it permanent.
The script overwrites only the Morphe patch files, then re-applies these local changes (step 5,
`sed`/edits at the end of the script; keep them when changing the script):

- GmsCore link-handling entry moved to the Advanced screen.
- `youtube/misc/gms/Fingerprints.kt`: the line `resourceLiteral(ResourceType.DRAWABLE, "ic_offline_no_content_upside_down"),`
  is removed (the fingerprint also matches without it).
- `shared/misc/gms/GmsCoreSupportPatch.kt`: `private object Constants` becomes `internal object Constants`,
  because the Photos GmsCore patch uses its PERMISSIONS, ACTIONS and AUTHORITIES.

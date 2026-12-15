# Xessex patches (private)

Patches for YouTube, YouTube Music and Google Photos, built as a Morphe patches file (`.mpp`).
This file is written so any person or AI tool can maintain the repo without prior context.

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
- `build.yml` – builds the `.mpp`. Runs when `check.yml` calls it, on every push to `main`,
  or manually (tick "sync" to take upstream first). When called for a sync, it runs
  `scripts/build-sync.sh` (below) and commits to `main` only after the build passes. Then it publishes a release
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
  extension classes). Files deleted upstream are deleted.
- New upstream files the synced code uses (found by imports, same-package names and extension class
  names), repeated until nothing more is needed; they are added to the list. Other new files are skipped.
- Strings of the patches in English and Vietnamese, and new strings the synced code uses. Only these two
  languages are kept in `addresources` (`values`, `values-vi-rVN`); other languages fall back to English.
- Not synced: `youtube/shared/Constants.kt` and `music/shared/Constants.kt` are own files without the
  lists of app versions (the APK repo builds the Google Play version with `-f` and falls back to a lower
  one when a patch fails), so new upstream versions never start a build.
- The versions of the Morphe patcher libraries in `gradle/libs.versions.toml`.

### Own files and upstream changes (`scripts/build-sync.sh`)

Only the 3 Morphe patches are taken from upstream. The Xessex patches (SponsorBlock, ads, background
playback, miniplayer, audio, Photos, …) are written here and never get Morphe code, even where their
files have the same path as a Morphe file. `scripts/upstream-base` holds the upstream commit of the
last sync. The build of a sync goes:

1. **Level 1**: upstream with its library versions. If the compiler fails on one of the shared
   settings files listed in `scripts/upstream-adapt.txt` (trimmed here, the 3 patches compile against
   them), that file gets only upstream's one-line edits in place, with their imports
   (`scripts/merge3.py edits`: renamed calls, new arguments), never new upstream code. Up to 3
   builds. Success → `scripts/upstream-base` moves to the new upstream commit.
2. **Level 2**: the same synced files, the library versions of this repository kept, no own file
   changed, `scripts/upstream-base` not moved (the next sync tries level 1 again). The commit is
   "Take upstream changes of the Morphe patches (library kept)" and the run shows a warning: fixes
   of the 3 patches keep arriving while a library change waits.
3. Otherwise the build fails, nothing is committed or released, and GitHub emails the owner.
   Fix by hand: read the compile error, change the own file the way upstream changed its copy, commit
   with `[skip ci]`, then run `check.yml` again.

Tested on the failure of 2026-12-15 (library 2.5.0-dev.3 replaced the boolean `includeWithImportExport`
of the `Setting` constructors with `ImportExport`): level 1 adapted `SharedYouTubeSettings.java`
(13 lines, 1 import) and built at the second attempt; with adapting made impossible, level 2 built.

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

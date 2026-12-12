# Xessex patches (private)

Patches for YouTube and YouTube Music, built as a Morphe patches file (`.mpp`).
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

The Morphe settings screen only has two entries: SponsorBlock and Advanced (spoof, PoToken, GmsCore).

## Layout

- `patches/src/main/kotlin/app/morphe/patches/` – patch code (Kotlin, runs at patch time).
  - `shared/misc/xessex/` – helpers used by the Xessex patches.
  - `{youtube,music}/misc/{gms,spoof}`, `shared/misc/{gms,spoof,potoken}` – the 3 Morphe patches.
- `extensions/` – Java code injected into the app (runs on the phone).
  - `shared-youtube/.../shared/xsb/` – SponsorBlock UI and logic.
- `patches/src/main/resources/addresources/` – strings (all languages).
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

- `check.yml` – daily at 02:17 UTC (or manually). Runs `scripts/sync-upstream.sh` against
  `https://github.com/MorpheApp/morphe-patches` branch `dev`. If ANY file of the 3 Morphe
  patches changed, it calls `build.yml`; otherwise it stops (no build, no release).
- `build.yml` – builds the `.mpp`. Runs when `check.yml` calls it, on every push to `main`,
  or manually (tick "sync" to take upstream first). When called for a sync, it commits the
  synced files to `main` only after the build passes. Then it publishes a release
  `v<version>-x<UTC date and time>` with the `.mpp`, keeping the last 3.

The APK repo (`revanced-magisk-module-private`) has the same split:
`check.yml` (daily 03:17 UTC) looks for a new `.mpp` release here (and a new De-Vanced
release for Google Photos), commits the new `.mpp` into `xessex/`, then calls its `build.yml`,
which builds the APKs and releases them. It needs the secret `PATCHES_TOKEN`
(a GitHub token with Contents: Read on this repo).

If a build fails, GitHub emails the owner and nothing is released; the previous release stays.

## What the sync takes

- Every file of the patch folders (`gms`, `spoof`, `potoken`, `fix/proto`, `clone`, and their extension folders).
- Every file of `scripts/upstream-files.txt`: what those patches use elsewhere (helpers, fingerprints,
  extension classes). Files deleted upstream are deleted.
- New upstream files the synced code uses (found by imports, same-package names and extension class
  names), repeated until nothing more is needed; they are added to the list. Other new files are skipped.
- Strings of the patches in every language, and new strings the synced code uses.
- The versions of the Morphe patcher libraries in `gradle/libs.versions.toml`.

Files changed on purpose here (the trimmed settings) are never synced. If upstream code needs a change
of them, the build fails, nothing is committed or released, and GitHub emails the owner.

## Switching the upstream source

```
scripts/sync-upstream.sh <git URL> <branch or tag>
```

Change the default URL/branch at the top of the script to make it permanent.
The script overwrites only the Morphe patch files, then re-applies one local change
(GmsCore link-handling entry moved to the Advanced screen).

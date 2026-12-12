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

`.github/workflows/build.yml`:

1. Runs daily (02:17 UTC), on push to `main`, or manually (Actions → Run workflow, tick "sync").
2. On the daily run it calls `scripts/sync-upstream.sh` to pull the 3 Morphe patches
   from `https://github.com/MorpheApp/morphe-patches` branch `dev`.
3. Builds. Only if the build passes does it commit the synced files to `main`.
4. Publishes a release `v<version>-x<run>` with the `.mpp`, keeping the last 3.

The APK repo (`revanced-magisk-module-private`) checks this repo's latest release every day,
puts the new `.mpp` in `xessex/`, builds the APKs, and releases them. It needs the secret
`PATCHES_TOKEN` (a GitHub token with Contents: Read on this repo).

If a build fails, GitHub emails the owner and nothing is released; the previous release stays.

## Switching the upstream source

```
scripts/sync-upstream.sh <git URL> <branch or tag>
```

Change the default URL/branch at the top of the script to make it permanent.
The script overwrites only the Morphe patch files, then re-applies one local change
(GmsCore link-handling entry moved to the Advanced screen).

# Xessex patches (private)

Patches for YouTube, YouTube Music and Google Photos, built as a Morphe patches file (`.mpp`).
This file is written so any person or AI tool can maintain the repo without prior context.
AI agents: read `AGENTS.md` first (what may be changed).

## What is in the bundle

| Patch | Apps | Origin |
|---|---|---|
| Hide ads | YouTube, Music | Xessex (own code) |
| Remove background playback restrictions | YouTube, Music | Xessex |
| Sanitize sharing links | YouTube, Music | Xessex |
| SponsorBlock | YouTube, Music | Xessex |
| Enable forced miniplayer, Hide Premium promotions, Enable exclusive audio playback | Music | Xessex |
| GmsCore support (Morphe MicroG 8), PoToken provider | YouTube, Music | Copied from Morphe, kept here as own code since 2026-12-28 |
| GmsCore support (Morphe MicroG, keeps the account after a force close) | Google Photos | De-Vanced, ported; uses the Morphe GmsCore constants |
| Spoof features (Pixel XL: unlimited storage, Pixel features) | Google Photos | Xessex module, ported |
| Enable DCIM folders backup control (off by default, not used by the APK repo) | Google Photos | Xessex module, ported |

The Morphe settings screen only has SponsorBlock and a switch for the PoToken (on by default). MicroG has no settings.

## Layout

- `patches/src/main/kotlin/app/morphe/patches/` – patch code (Kotlin, runs at patch time).
  - `shared/misc/xessex/` – helpers used by the Xessex patches.
  - `{youtube,music,shared}/misc/{gms,potoken}` – MicroG and PoToken. `misc/spoof` only has the user agent
    part (the app names itself with its original package name), which GmsCore support needs.
  - `googlephotos/` – the Photos patches (own code): `misc/gms` (MicroG, package
    `app.morphe.android.apps.photos`), `misc/login` (account kept after a force close; uses obfuscated
    method names `o`/`p`, the first thing to check if Photos logs out again), `misc/features`,
    `misc/backup`, `shared/Constants.kt`.
- `extensions/` – Java code injected into the app (runs on the phone).
  - `shared-youtube/.../shared/xsb/` – SponsorBlock UI and logic.
  - `googlephotos/` – `SpoofFeaturesPatch.java` (Build values and device tier for Photos).
- `patches/src/main/resources/addresources/` – strings (English and Vietnamese only).

## Build

Needs JDK 21 and the Android SDK (CI has both).

```
./gradlew :patches:checkStringResources
./gradlew :patches:buildAndroid -PpatchesName="Xessex"
# output: patches/build/libs/patches-<version>.mpp
```

`./gradlew :patches:compileKotlin` works without the Android SDK; the Java extensions need it.

## MicroG and PoToken

- The apps need **Morphe MicroG 8.0 or newer**, package `app.morphe.android.gms`
  (https://morphe.software/microg). MicroG 7 (`app.revanced.android.gms`) does not work: YouTube and Music
  show a dialog about it. The new MicroG copies the accounts of the old one, so install it before
  uninstalling the old one. The name is `GMS_CORE_VENDOR_GROUP_ID` in `shared/misc/gms/GmsCoreSupportPatch.kt`
  (Photos uses it too) and `getGmsCoreVendorGroupId()` in the extension.
- YouTube stops the playback of a patched app after about a minute without a PoToken it accepts.
  `PoTokenProviderPatch` makes the app get it from:
  - YouTube: MicroG 8, which makes it on the device;
  - YouTube Music: PotHelper (https://github.com/MorpheApp/PotHelper) if it is installed, otherwise MicroG 8
    like YouTube. Morphe says the tokens MicroG makes on the device only work in YouTube, so if songs stop
    after a minute, install PotHelper. It is no longer developed by Morphe.
- MicroG 8 also has a token API (`app.morphe.microg.api…`). **Do not use it**: it is a private service for
  the official Morphe patches only, and an app must state that it is patched with those.
- Spoof video streams was removed on 2026-12-28: it changed upstream almost daily and broke the builds.
  If the tokens stop working, there is no other way to play videos in these apps until this is fixed here.

## Automation

- `build.yml` – builds the `.mpp` and publishes a release `v<version>-x<UTC date and time>`, keeping the
  last 3. Runs on a push to `main` (not with `[skip ci]`), for pull requests (no release), or manually.
- `check.yml` – dispatched by the Cloudflare Worker `gh-dispatch`, or manually. Calls `build.yml` when `main`
  has code that is not in the last release, e.g. when a push could not build because the Actions minutes
  of the month were used up.

**Nothing is taken from upstream Morphe by itself, and there is no AI fixer.** So the code only changes when
somebody changes it, and a build cannot break because of upstream. (Until 2026-12-28 scripts and an AI
synced the Morphe patches: see the git history before that date, folder `scripts/`.)

The APK repo (`revanced-magisk-module-private`) looks for a new `.mpp` release here and for new app
versions on Google Play, builds the APKs and releases them; see `xessex/README.md` there, also for the Worker.
A new app version on which a patch fails is skipped: the next lower version is built, so the apps keep
working on the older version until the patch is fixed here.

If a build fails, GitHub emails the owner and nothing is released; the previous release stays.

## Taking a fix from Morphe by hand

Needed only when an app version or MicroG changes something these patches use. Look at the history of the
same file in https://github.com/MorpheApp/morphe-patches (branch `dev`; since December 2026 the files are
called `MicroGSupportPatch`, here still `GmsCoreSupportPatch`), and copy only the lines of that fix.
Differences to keep:

- No settings of MicroG and app links, and only one switch for the PoToken; the Ignore button turns the battery dialogs off.
- `youtube/misc/gms/Fingerprints.kt` has no `ic_offline_no_content_upside_down` filter (Google Play delivers
  no such drawable).
- `object Constants` in `shared/misc/gms/GmsCoreSupportPatch.kt` is `internal`, as Photos uses it.
- The push token part of `GmsCoreSupportPatch.kt` is skipped when an app version lacks its code.
- `all/misc/resources/AddResourcesPatch.kt` skips languages without translations (only English and
  Vietnamese are kept).
- `youtube/shared/Constants.kt` and `music/shared/Constants.kt` have no lists of app versions.

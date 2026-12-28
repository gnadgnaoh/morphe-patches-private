# Instructions for AI agents (Copilot, Claude, Gemini)

Read README.md for the whole picture. This file holds the rules for changing code.

## What this repository is

A private Morphe patches bundle (`.mpp`) for YouTube, YouTube Music and Google Photos.

1. **The Xessex patches**, written here: SponsorBlock (`*/layout/sponsorblock/`, `extensions/.../xsb/`),
   Hide ads (`*/ad/`), background playback, miniplayer, exclusive audio, Hide Premium, Sanitize sharing
   links, Google Photos (`googlephotos/`), helpers in `shared/misc/xessex/`. Some have the same path as
   a Morphe file, but the code is different. **Never copy Morphe code into them.**
2. **GmsCore support and PoToken provider** (`*/misc/gms/`, `*/misc/potoken/`), copied from
   https://github.com/MorpheApp/morphe-patches and kept here as own code since 2026-12-28. Nothing syncs them.
   When a new app version or MicroG version needs a fix, take only the lines of that fix from upstream
   (README.md, "Taking a fix from Morphe by hand").
3. **The shared settings classes and screens**, trimmed to SponsorBlock and one PoToken switch (MicroG has no settings).

## Rules

- Do not add an automatic sync with upstream, an AI fixer, or the Spoof video streams patch again unless
  the owner asks: they were removed on purpose.
- Never use the token API of MicroG (`app.morphe.microg.api…`) or its statement (README.md).
- Keep setting keys (`"xsb_…"`, `"morphe_…"`) and default values: the saved settings of the users use them.
- Keep the file NOTICE and the copyright headers.
- Change only what the task needs. Never remove a feature or a patch to make the build pass.
- Texts are in English (`values`) and Vietnamese (`values-vi-rVN`); add both.
- Maintenance commits that change no code: end the subject with `[skip ci]`, because every other push to
  `main` builds and releases, and Actions minutes are limited.

## Building

Needs the Android SDK (platform 37.0, `ANDROID_HOME`) and JDK 21.

```
./gradlew :patches:checkStringResources
./gradlew :patches:buildAndroid -PpatchesName="Xessex"
```

Java errors look like `path/File.java:25: error: …`, Kotlin ones like `e: file:///path/File.kt:12:5 …`.

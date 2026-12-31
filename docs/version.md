# App version

`versionName` stays `1.0.0` until it is changed by hand in `app/build.gradle.kts`.

`versionCode` is the git commit count (`git rev-list --count HEAD`). If git is missing or the folder is not a repository, the build uses `1`. The value is never below `1`, so `adb install -r` still works over an installed build whose `versionCode` is `1`.

Google Play uploads need a strictly increasing `versionCode`. The commit count satisfies that as long as commits only grow and history is not rewritten to a shorter count. A Play upload must still use a `versionCode` higher than every code already published on Play.

The Settings screen, Other tab, About card shows `versionName`, `versionCode`, build type, git short hash, a `+dirty` suffix when the working tree had uncommitted changes at build time, and the build time in the device local time zone.

A tap or long press on that card copies one line such as `WeddingCue 1.0.0 (build 123, release, a1b2c3d+dirty, 2026-12-31 07:30)`.

# Contributing

For bug reports and feature requests, see the [README](README.md#report-a-bug).
Pull requests merge through a [merge queue](#pull-request-checks).

Run commands from the repository root.

## Prerequisites

- A JDK. The Gradle 9.9.4 wrapper downloads JDK 27 for the daemon if needed (`gradle/gradle-daemon-jvm.properties`).
  The JVM target is 17.
- Android SDK Platform 37.1 (`platforms;android-37.1` in `sdkmanager`), with the SDK path in `local.properties`
  (`sdk.dir=…`). The Android modules compile against API 37.1, and the app targets API 37.

## Running

**Android:** `./gradlew :androidApp:assembleDebug` builds `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.
The debug and release builds share an application ID but use different signing keys. To switch between them,
check [what uninstalling removes](README.md#privacy), then uninstall the current build. To install a debug build
over a release or prerelease build and keep the app's data, export the [local Android signing](#signing)
environment variables for that build's keystore and build with
`./gradlew :androidApp:assembleDebug -Ptessera.signedDebug=true -PconventionsVersion=X.Y.Z`, where `X.Y.Z` is the
installed build's version up to the `+`. That signs the debug APK with the release signing configuration instead of the
debug key, so `adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk` updates the installed app in
place. Without [the version](#the-version-of-a-local-build), Android refuses the APK as a downgrade. If the installed
build is the stable release 100.4.0 or older, the debug APK gets a higher version code than the published one, so going
back to the published APK needs an uninstall, which deletes the app's data.
[Go back from a canary or nightly](README.md#go-back-from-a-canary-or-nightly) explains the codes.

**macOS:** `./gradlew :desktopApp:run` launches the desktop app. To use a fresh app data folder, run:

```sh
./gradlew :desktopApp:run -Dsankaku.debug.dataDir="$(mktemp -d)" -Dsankaku.debug.safeOnly=true
```

With `dataDir`, Tessera keeps tokens in memory instead of using your keychain. It still shares the cache and
Downloads folder with your regular installation. Other launch flags:

- `-Dsankaku.sample=true` opens the compatibility sample for the Material 3 Expressive components.
- `-Dsankaku.debug.expireAccessToken=true` substitutes an invalid access token when restoring a saved session
  with an unexpired refresh token. It has no effect with `dataDir` or in demo mode, which start without a saved
  session.
- `-Dsankaku.debug.safeOnly=true` holds G only on for the run: `rating:s` replaces any rating tag in every search,
  also when signed in.
- `-Dsankaku.debug.crash=ui` triggers a window error three seconds after you reach the main UI. The crash report
  goes to `crash.txt` in the app data folder. Demo mode keeps it in memory, so no
  [crash notice](README.md#report-a-bug) follows at the next launch.
- `-Dsankaku.debug.crash=thread` triggers a background error at the same point. The app keeps running and writes no
  crash report.

### The version of a local build

CI passes [the version](#releases) to every canary, nightly and release build. A local build has none unless you pass
it:

```sh
./gradlew :androidApp:assembleDebug -PconventionsVersion=100.4.1
./gradlew :desktopApp:createDistributable -PconventionsVersion=100.4.1 -PconventionsPackageVersion=100.4.1
```

- **`conventionsVersion`** is the version that the app and its crash reports show, and Android's `versionName`. Android's
  `versionCode` is [computed from it](https://github.com/dev-marzahn/conventions/blob/main/docs/plugins.md#how-versioncodes-are-ordered).
  It also takes the version of a canary or nightly, such as `100.4.0+10.41cebfe`. Without it, the app shows `dev` and
  offers no updates, and the APK has version `0.0.0` with `versionCode` 10000.
- **`conventionsPackageVersion`** is the version of the macOS app bundle, always `X.Y.Z`. Without it, the bundle has
  version 1.0.0. `createDistributable` leaves the bundle in `desktopApp/build/compose/binaries/main/app/`.

### Features by channel

[`androidApp/features.toml`](androidApp/features.toml) lists the unfinished features and the channels whose builds have
them. The build turns each into a constant of the generated `Features`. A release never has one: to ship a feature,
delete its flag and the code it replaces.

- **`QUEUE_WALL`**, the wall: on a phone, the queue page shows the kept posts as pictures under their sources. Without
  it, the page lists them in rows.

CI sets the channel: a canary or nightly, and the smoke build [the walk](#the-walk) runs on, have the features that list
theirs, and a release has none. On your machine, [`./kotlin`](#building-with-the-kotlin-toolchain) takes the channel from a
variable, for debug APKs too. With Gradle, a build gets its features as follows:

| Build | Channel | Features it has |
| --- | --- | --- |
| A debug APK, also in [demo mode](#demo-mode) | None needed | All |
| A release APK | `release`, the default | None |
| A smoke build | `release`, the default | None. With `-PconventionsChannel=canary`, those that list `canary` |

The desktop app has no phone queue page, so it has no flag for it.

### Demo mode

`./gradlew :desktopApp:runDemo`, or a debug APK launched with `--ez demo true`, shows generated posts and books for test
runs and screenshots. The `:demo` module answers Sankaku requests inside the app and keeps sign-in, favourites, votes
and follows in memory until you quit. Save stores nothing, and “Open in browser” opens the real site.

The books are made of the generated images and GIF. A tag search in Books finds each book with a page that has the
tag: `filler` finds all of them, `animated` only one. The details of a bundled image or GIF have a “From the book”
row that opens the first of these books with that post. Recommended posts, book series and “Continue reading” are
empty, and favouriting a book fails.

To regenerate the bundled media, run `demo/generate-media.sh` with the path to an OFL font such as Noto Sans as its
argument. You need FFmpeg with the `drawtext` filter and the `libx264` and `aac` encoders. The script deletes the
contents of `demo/resources/demo/` before generating the files.

To start the desktop app with a large queue, set `sankaku.debug.seedQueue` to the number of kept posts:

```sh
./gradlew :desktopApp:runDemo -Dsankaku.debug.seedQueue=5000
```

The kept posts use the bundled demo media and are spread over several sources. The seed is gone when you quit the
app, whereas Android keeps it between launches.

To seed a large queue of kept posts on an Android emulator with real-size images, an animated GIF, and 1080p/4K
videos, generate the media with `demo/generate-real-media.sh` (needs FFmpeg with `libx264`, `aac`, `libvpx-vp9` and
`libopus` encoders; defaults to `/tmp/tessera-real-media`), copy it into the app's `files/` directory, and launch the
debug APK with `seedQueue` and `seedMediaDir`:

```sh
demo/generate-real-media.sh /tmp/tessera-real-media
./gradlew :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
adb push /tmp/tessera-real-media /data/local/tmp/real-media
adb shell "run-as dev.marzahn.tessera sh -c 'mkdir -p files && rm -rf files/real-media && cp -r /data/local/tmp/real-media files/real-media'"
adb shell rm -rf /data/local/tmp/real-media
adb shell am start -S -W -n dev.marzahn.tessera/dev.marzahn.sankaku.MainActivity \
  --ez demo true --ei seedQueue 5000 \
  --es seedMediaDir /data/user/0/dev.marzahn.tessera/files/real-media
```

Keep `seedMediaDir` outside the app's `cache/` directory; the app rejects paths under `cache/` because Android purges
cache files under storage pressure, and it fails at launch if any generated file is missing or unreadable. Omit
`--es seedMediaDir` to seed the queue with the bundled demo media instead.

To test a cold start after heavy use, add `--ez seedHeavyUse true`. Beside the kept posts, it seeds 3,000 sources
found on another search, 100 faded sources, a full seen history, thousands of learnt tags and an image cache with
previews. Faded sources are ones an older version took out of the queue and saved separately; the app puts them back
at launch. With the debug APK installed, run:

```sh
adb shell am start -S -W -n dev.marzahn.tessera/dev.marzahn.sankaku.MainActivity \
  --ez demo true --ei seedQueue 6000 --ez seedHeavyUse true
```

The first launch writes the seed before it shows the app, so `am` can report a timeout. The seed is complete when
this command finds the file:

```sh
adb shell run-as dev.marzahn.tessera ls files/demo-files/demo-seed-media.txt
```

Run the same `am start` command again to start cold with that data. `seedHeavyUse` does nothing without `seedQueue`.
The app keeps the seed between launches. It replaces the seed when you change the number of posts, add or remove
`seedMediaDir`, add or remove `seedHeavyUse`, or install a build with a newer version of the seed. The launch that
writes the seed also puts its faded sources back at the end of the queue and saves them there as ordinary sources, so
later launches have none to restore.

### The smoke build

`./gradlew :androidApp:assembleSmoke` builds `androidApp/build/outputs/apk/smoke/androidApp-smoke.apk`. It is shrunk
with the release build's R8 rules, signed with the debug key and always in [demo mode](#demo-mode). It doesn't get the
profile recorded for the [release APK](#baseline-profile). [The walk](#the-walk) runs on it.

Like a debug APK, it can't be installed over a stable, nightly or canary build, or over a debug build made with
`tessera.signedDebug`. Check [what uninstalling removes](README.md#privacy), then uninstall that build first.

If you install the smoke build by hand, it differs from a debug APK in demo mode:

- Links, “Open in browser” and Share open nothing, and the app has no internet permission.
- `seedQueue` is the only extra it reads, and only at a cold start. It ignores `seedHeavyUse` and `seedMediaDir`.
- Each cold start writes the seed again.
- It has the [features by channel](#features-by-channel), such as the wall, only when built with
  `-PconventionsChannel=canary`.

`-S` stops the running app first. Without `seedQueue`, the queue starts empty:

```sh
adb install -r androidApp/build/outputs/apk/smoke/androidApp-smoke.apk
adb shell am start -S -n dev.marzahn.tessera/dev.marzahn.sankaku.MainActivity --ei seedQueue 40
```

## Building with the Kotlin Toolchain

`./kotlin` builds both apps without Gradle, with [a fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain).
[The checks on PRs](#pull-request-checks), [canaries, nightlies](#canary-and-nightly) and [releases](#releases) use it.
The modules are listed in `project.yaml`. Each has a `module.yaml`. `base.module-template.yaml` holds the settings that
all modules share. `common.module-template.yaml` adds those that all modules except `fastTestTimeout` and this repo's own
build plugins share. The script downloads the toolchain and JDK 25, which compiles the code and runs the tests and the
desktop app. Gradle uses JDK 27 instead.

**Build:** `./kotlin build` builds every module, with Android's debug variant. `-v` chooses the variants:

```sh
./kotlin build -v debug -v release -v smoke
```

The APKs are `build/tasks/_androidApp_buildAndroidDebug/androidApp-debug.apk` and the same for `Release` and `Smoke`.

**Version:** name it in `CONVENTIONS_VERSION`, which takes the same values as
[`conventionsVersion`](#the-version-of-a-local-build) and has the same effect on the app and the APK:

```sh
CONVENTIONS_VERSION=100.4.1 ./kotlin build -m androidApp
```

**Features:** name the [channel](#features-by-channel) in `CONVENTIONS_CHANNEL`. Without it, every build gets the
features of `release`, debug APKs too. For a debug APK with all features, run:

```sh
CONVENTIONS_CHANNEL=debug ./kotlin build -m androidApp
```

**Signing:** the release APK is signed from [the same four variables](#signing) as with Gradle, and is unsigned if none
is set. If only some are set, its build fails and names the missing ones. To install a debug APK
[over a release or prerelease build](#running), build it with the installed build's version, then replace the debug key's
signature with the release key's. `ANDROID_HOME` has to hold your SDK's path, and `37.0.0` stands for an installed version
of the build tools:

```sh
"$ANDROID_HOME/build-tools/37.0.0/apksigner" sign --ks "$ANDROID_KEYSTORE_FILE" \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD --ks-key-alias "$ANDROID_KEY_ALIAS" --key-pass env:ANDROID_KEY_PASSWORD \
  build/tasks/_androidApp_buildAndroidDebug/androidApp-debug.apk
```

**DMG:** on a Mac, check that the app doesn't contain `:demo`, then package it. `package` doesn't run that check itself:

```sh
./kotlin check noDemo -m desktopApp
CONVENTIONS_VERSION=100.4.1 ./kotlin package -m desktopApp --format=dmg
```

The second command prints the path of the DMG, here `build/tasks/_desktopApp_dmgJvm/Tessera-100.4.1.dmg`. The DMG is for
the processor of the Mac that makes it. Its version is the `X.Y.Z` of `CONVENTIONS_VERSION`, and 1.0.0 without one. The
app's name, bundle ID, icon, heap limit and Java modules are under `desktopApp` in
[`desktopApp/module.yaml`](desktopApp/module.yaml) for `./kotlin`, and in `desktopApp/build.gradle.kts` for Gradle.
Change them in both.

**Check a change:** run this in place of [`./gradlew affectedCheck`](#checks):

```sh
./kotlin do affected-check
```

It compiles every module except the Android app's release and smoke variants, runs the fast tests your change can reach,
Android host tests included, and runs detekt on the Kotlin files you changed. The conventions'
[Test tiers on the Kotlin Toolchain fork](https://github.com/dev-marzahn/conventions/blob/main/docs/toolchain/test-tiers.md)
explains how it picks the tests.

`./kotlin do fast-check` runs every fast test and every check listed under **Checks** below, except `lint`.
`./kotlin do pull-request-check` does the same with detekt on the changed files only.

**Test:** this runs one fast test class. Name its module and a platform its folder is for (`jvm` or `android`). The run
fails if it includes a module or platform without that class:

```sh
./kotlin test -m sharedUI --platform jvm --include-classes '*QueueRowsTest'
```

Every command here leaves out [heavy tests](#checks) except `./kotlin do heavy-tests`, which runs only the tests tagged
`heavy`, and no device test. Don't run it locally. Both [time limits](#time-limits-on-fast-tests) apply to fast tests,
also in `./kotlin test`. The module `fastTestTimeout` sets the 2-minute limit. After a change to its code, run
`./kotlin do fast-check`: `affected-check` picks no test for it.

**Demo mode:** this starts the desktop app in [demo mode](#demo-mode), with the heap limit of the installed app. Add
`-Dsankaku.debug.` flags inside the quotes:

```sh
./kotlin run -m demoLauncher --jvm-args="-Xmx512m -Dsankaku.debug.safeOnly=true"
```

**Checks:** this runs every check except the tests:

```sh
./kotlin check --skip tests
```

- `detekt` and `copyPaste` are the conventions'
  [detekt](https://github.com/dev-marzahn/conventions/blob/main/docs/toolchain/detekt.md) and
  [copy-paste check](https://github.com/dev-marzahn/conventions/blob/main/docs/toolchain/copy-paste.md), with the config
  and the baselines that Gradle uses. `detekt` covers all variants of the Android app.
- `lint` is [Android Lint](#android-lint) on the app's debug variant and the shared modules, with the baselines that
  Gradle uses. Check the other variants one at a time, with `./kotlin check lint -v release` and
  `./kotlin check lint -v smoke`. If you repeat `-v`, only the last variant of the app is checked.
- `crashReportScript` tests [the crash report script](#reading-a-crash-report), with the plugin in
  `androidApp/crashReportScript`. It needs `jq` and the SDK package `cmdline-tools;latest`, with the SDK path in
  `ANDROID_HOME` or `local.properties`.
- `noDemo` is explained below.

**Koin:** `compileIncrementally: false` in both apps and `demoLauncher` stands in for Gradle's `strictSafety`: after a
change in one of them or a module it uses, the Koin compiler sees every file of that module again. It reports `KOIN-W003`
for `startKoin`, because it can't follow the computed list of `appModules`, so it doesn't check the whole app's graph.

**No demo in a shipped app:** the build of the Android release variant fails if it contains `:demo`, also through
another module. For the desktop app, `./kotlin check noDemo` fails, with the plugin in `desktopApp/noDemo`. CI runs it on
every PR, and before it makes a DMG.

**The open-source licences:** the plugin in `sharedUI/licenceList` makes the list that Settings → About shows, from the
output of `./kotlin show dependencies`. The build fails if that output has a line the plugin can't read. The plugin makes
the list again when a file in `sharedUI/licences/` or one of the `dependencyFiles` in its `plugin.yaml` changes. If
`:sharedUI` starts to use another module of this project, add that module's `module.yaml` to `dependencyFiles`, or the
build fails. If `:sharedUI` or a module it uses applies another template, add the template there too. The build doesn't
fail without it, but a change in the template then doesn't update the list.

`AboutTest` fails when a library has no licence text. Add the text to `sharedUI/licences/licenses/`, or, if the list has
no licence for the library, name it in `sharedUI/licences/libraries/`, as in `guava.json`. Gradle reads both folders too.

## Baseline profile

The release APK contains a baseline profile, so Android can compile the code of a cold start to the queue page ahead
of time. The profile is recorded in
[`cold-start.txt`](androidApp/baselineProfiles@release/cold-start.txt). Record it again when you change, rename
or move code that runs between launch and the queue page. The build ignores entries that no longer match the code
and doesn't tell you what the profile misses.

You need `adb` on your `PATH` and a running emulator with Android 13 or newer, without Tessera installed. If more
than one device is connected, set `ANDROID_SERIAL` to the emulator's serial. Then build the app and record it, with
[`./kotlin`](#building-with-the-kotlin-toolchain) or with Gradle.

**With `./kotlin`**, which builds the releases, the script records the debug APK. It has the original names, and the
features of a release as long as `CONVENTIONS_CHANNEL` isn't set:

```sh
env -u CONVENTIONS_CHANNEL ./kotlin build -m androidApp
androidApp/record-profile.sh kotlin
```

**With Gradle**, it records a release APK:

```sh
./gradlew :androidApp:assembleDebug :androidApp:assembleRelease -Ptessera.recordProfile=true
androidApp/record-profile.sh gradle
```

`tessera.recordProfile` builds the release APK without R8 and signs it with the debug key, so that the script can
install it over the debug APK and record the original names. Use the property only for recording: nothing
stops a local release build while it's set.

The script turns on airplane mode, [seeds heavy use](#demo-mode), starts the app cold several times and rewrites
`cold-start.txt`. It then uninstalls Tessera and turns airplane mode off. It fails and leaves `cold-start.txt` as it was
if the starts were too slow for Android to record most methods as part of the startup. Run it again when the computer is
less busy.

Check that a release build accepts the new profile, then commit the file:

```sh
./kotlin build -m androidApp -v release
```

This build fails if it can't read an entry, or if the APK's profile has none of the app's own classes. Gradle's
`:androidApp:assembleRelease` fails for the second reason too. The file is in `baselineProfiles@release/`, so only the
release APK gets its entries: [the smoke build](#the-smoke-build) has none of them.
[No check on a PR builds the release APK](#the-release-variant).

## No live checks

Nothing in this repo runs automated requests against Sankaku's servers: no discovery runs, surveys or probes.
[The walk](#the-walk) uses generated posts in an app without internet permission. Cover an endpoint
change with tests on Ktor's `MockEngine`, and check the app itself in demo mode.

## Module boundaries

- In `:sharedLogic`, `:sharedUI` and `:demo`, code for both platforms is in `src` and its tests in `test`. Code for one
  platform is in `src@jvm` or `src@android`, and its tests in `test@jvm` or `test@android`. The root `build.gradle.kts`
  maps these folders to Gradle's source sets, and `config/detekt/detekt.yml` lists the test folders.
- Keep `:sharedLogic` free of Compose dependencies.
- Put shared screens in `:sharedUI`. Only `ui/theme` and `ui/components` may opt in to
  `ExperimentalMaterial3ExpressiveApi`; use those components in screens to isolate changes to the experimental API.
- `:desktopApp` and `:androidApp` host the UI and start Koin: they call `startKoin` with `:sharedUI`'s
  `appModules`. Both apps enable the Koin compiler's `strictSafety` graph checks. `:sharedUI` leaves `strictSafety`
  off and never starts Koin outside its tests.
- [The smoke build](#the-smoke-build) (`androidApp/src@smoke`) and `:desktopApp:runDemo` are always in demo mode. The
  debug APK (`androidApp/src@debug`) starts in it only with `--ez demo true`. The release APK and the DMG never do:
  CI makes neither if it contains [`:demo`](#building-with-the-kotlin-toolchain). Desktop tests also use
  `desktopApp/demoLauncher`.

## API rules

- Set endpoint-specific Sankaku headers in [`apiRequest`](sharedLogic/src/dev/marzahn/sankaku/api/Request.kt).
- Use `HeaderSet.POSTS` when fetching posts. The V2 header set can strip `file_url` and `sample_url` from
  responses. Voting uses `HeaderSet.V2`.
- Bearer tokens go only to `sankakuapi.com`. Auth calls (login, exchange, refresh) use the auth client, which has no
  `Auth` plugin.
- Never print or log tokens, passwords, user fields, ids, md5s or query strings.
- No load on Sankaku beyond what the user asked for: every request goes through the rate limiter each time it's sent,
  including resends and retries. Nothing polls, a background tab doesn't load, and API calls aren't retried
  automatically. The exceptions:
  - When the network comes back, the shown tab retries these loads once if they failed because Sankaku couldn't be
    reached:
    - a grid's pages, saved place and previews
    - a post tab's post, and a post's preview, sample and file in the viewer, but not a video
    - a Books list's pages, the Continue reading shelf, a book series, and the first pages of each shown book row
    - the book in the reader, and each page's sample (or the file when there is none), or its preview for a video,
      animation or Flash
    - an open tag page

    The tab's other loads don't retry. On desktop, focusing the window after a request failed to connect retries the
    same loads, even while still offline.
  - The outbox's favourites, votes and follows are sent at launch and whenever the connection may be back, one round
    at a time that stops at the first that must wait.
  - A book place that couldn't reach Sankaku is sent again when the network comes back or, on desktop, when you
    focus the window after a request failed to connect. Once the saved sign-in is restored at launch, the places left
    unsent for the signed-in account are sent again.
  - While signed in, the Continue reading shelf loads each time it's shown, also when you close the reader or come
    back to the app. The shown shelf loads again for each book place that reaches Sankaku.
  - A grid page that ran past Sankaku's search-time limit (408) is asked once more before it shows its error.
  - When the first or next page of a grid or Books list has nothing new to show, the same load asks for up to 5 more
    pages, until one does.
  - Signing in or out, or turning G only on or off while signed in, loads the shown grid, Books list or book series
    again, and the shown Continue reading shelf unless you signed out. It also asks again for a shown post's “From the
    book” row, unless it's cached. If the change starts or stops limiting results to G posts, a shown post's Parent,
    Children and Recommended strips load again too, unless they're cached.
  - Signing in or out also asks again for a shown post that failed to load or was still loading, and for the first
    pages of each shown book row, unless they're cached.
  - A tab that was hidden during one of these changes catches up once you go to it. Leaving a tab stops its search for
    a saved place and Following's read of the followed tags. Going back starts them over, reusing cached pages of posts.
  - A grid opened at a saved place asks for the page it was on. If the post isn't there, the grid looks through up to
    5 pages from the post's upload time, or up to 20 from the start of a search it can't narrow by date. For you asks
    only for the saved page. A Books list opened at a saved place asks for the page it was on, then for the first page
    if that one is empty.
  - Following loads its first page before its saved place, to check for new posts. When it opens or reloads, it also
    reads the list of followed tags, up to 50 pages of 40. “Try again” after it couldn't find the saved place
    doesn't read them again. At the top, Following loads further pages until it reaches the newest post from the last
    visit or holds 200 posts.
  - Following or unfollowing a tag loads nothing for a Following you aren't looking at, even a preloaded one. Once
    Sankaku accepts the change, the next load of Following asks for its pages again instead of using cached ones. A
    Following you opened before loads its first page and reads the followed tags again when you go back to it. If
    “Continue”, or “Catch up” on the queue page, had loaded it from the place you left off, it looks for that place
    again, as for a saved one, and loads from there, or from the first page if it can't find the post. The change
    itself doesn't reload a Following on screen. A Following on screen catches up the next time it reloads, or when
    you leave it and come back. One under an open viewer counts as on screen. The same goes for any other search with
    `feed:following` in it, except that it has neither button and never reads the followed tags. All these loads wait
    while a follow or unfollow is being sent.
  - A grid loads its next page when you're within 12 posts of the last loaded one, and a Books list when you're within
    6 books.
  - Each book row shown in a Books list or book series loads the book's first pages, unless they're cached or Sankaku
    lists the book as pending.
  - A post's details load the full post for its tags, unless it's cached. On a phone, they do so half a second after
    the post is shown, even if you don't open them. The Parent, Children and Recommended strips load once they're on
    screen, unless they're cached. So does the “From the book” row, but only for a post that Sankaku marks as being
    in a visible book.
  - The app looks up the tags it hasn't learnt yet, one at a time: those of the shown search, and those of all recent
    searches when you open search. A tag isn't looked up again until the app restarts or you use “Clear everything”.
  - A grid fetches the preview of every post on the pages it loads, including those off screen. Keeping a post from a
    grid on a phone fetches its sample (or the file when it has none), unless it's a video, animation or Flash.
  - On a phone, the viewer loads the posts on either side: the preview, plus the sample (or the file when it has none)
    unless the post is a video or Flash.
  - Once the current page of a book has loaded, the reader fetches the next 3 pages: the sample (or the file when there
    is none), or only the preview for a video, animation or Flash. For a book opened from a list, it also loads the
    books on either side, each with the pages it would show. For a series opened from the Books list, it loads the
    series too, to offer the next volume. Opening the details of a book opened from a series loads the series to show
    the book's place in it.
  - The tabs one swipe away preload by the screen on top of them. A grid on top, once the saved sign-in is
    restored, loads the page at its place, or its first page, and the previews that fill the first screen. A post
    on top loads its post and the image it shows first: the preview, plus the sample (or the file when it has
    none) unless the post is a video, animation or Flash. A book screen on top preloads nothing. If signing in or out,
    or turning G only on or off, changes a grid's search, the grid preloads again.
  - The queue page loads something only in a build [without the wall](#features-by-channel):
    - A source's row on screen loads the first page of its search and the previews it shows, unless the source already
      has a preview for that search. Rows for Books searches load nothing, nor do rows for searches with nothing
      besides order, rating and `-fav:` tags, such as Popular, Top or an empty search.
    - While Following is in the queue, opening the page loads Following's first page for the Following line. Turning
      G only on or off while the page is open loads it again.

    The wall loads neither a source's search nor Following. A tile without a preview in the image cache shows its
    title.
  - The “Found here” sheet and the card offered when you leave a block load the same as a source's row for each
    search they list. The sheet lists every search, so it also loads those scrolled out of view. The card lists only
    the first few.
  - Sort loads the first page of the search, and the previews it shows, for its card and the one after it. If the
    card offers Follow instead, Sort also loads the first page of that search, newest first.
  - For Follow instead, Sort looks up the tag of its card and the one after it, and a source's grid looks up its tag
    once its last page has loaded. This happens only while signed in, for a search of a single tag that isn't
    known to be something other than an artist. A tag that was found isn't looked up again for that account until the
    app restarts.
  - A call to `sankakuapi.com` answered with 401 is sent once more if `AuthSession` has a new token for it, from a
    refresh for this call or for another one. Auth calls and calls to other hosts aren't resent this way.
  - When the signed link of an image or a file to save is missing, expired, refused with 401, 403, 404 or 410, or
    redirects to an unsigned link, the app asks the API for the post again and downloads once from the fresh link.
  - When a post's preview is an AVIF with more bits per channel than the platform can decode, the app asks for the
    post if it isn't cached. If the post is a PNG, JPEG or WebP image whose sample has a different URL from its file,
    the app loads the sample instead. Otherwise the preview fails to load.
  - A request to the image hosts is retried up to 4 times after a connection timeout and up to twice after any other
    I/O error, with a growing delay.
  - Videos stream from the post's sample or file URL through the platform's player, outside the rate limiter.
- A network error, timeout, 403, 429 or 5xx never signs the user out, and a token refresh happens only inside
  `AuthSession`'s mutex.

## Saved files

The format of a file the app saves only expands:

- Add optional fields with a default. Never remove or rename a field or a saved value, change what it means or raise
  a format version. Without `@SerialName`, a field or an enum value is saved under its Kotlin name and a route type
  under its class name with the package, so renaming one or moving a route type changes the file.
- Put a new kind of value, such as a route type, a kind of unsent change or an enum value, in a new field too. An
  older build can't decode a file with a value it doesn't know.
- Don't add fields to the saved sign-in, which includes `UserSummary`. Builds up to 100.4.0 reject a saved sign-in
  with a field they don't know, so going back to one of them would sign the user out. Later releases skip the field.

Someone can [go back from a canary or nightly](README.md#go-back-from-a-canary-or-nightly) to the stable release it's
based on, or to any older version on a Mac, and that build has to read the file. Its next save drops only the fields
it doesn't know.

Read a saved file with `readSaved<T>()` from
[`SavedFile.kt`](sharedLogic/src/dev/marzahn/sankaku/data/SavedFile.kt). It returns null if the file
is damaged and leaves [an entry in the platform's log](README.md#privacy). It also returns null, without an entry, if
the file is missing or the system can't read it. Don't catch a decoding error yourself: the damage would go unlogged.

- If decoding takes more than one call, as in `SeenStore`, put all of it in `nullIfDamaged { … }`, which logs any
  exception from the block.
- If the file holds something the user would lose, such as unsent changes, keep the damaged text in a
  [`KeptCopy`](sharedLogic/src/dev/marzahn/sankaku/data/KeptCopy.kt), as `Outbox` does: pass its
  `keep` as `whenDamaged`, and call `flush` before each save, so that the damaged file isn't overwritten before its
  copy is written. Delete the copy whenever the user clears the data it came from.

## Versions

Pin the [dev-marzahn/conventions](https://github.com/dev-marzahn/conventions) catalog and plugins
in [`settings.gradle.kts`](settings.gradle.kts). Keep both Gradle pins, the pins
[for the Kotlin Toolchain](#versions-for-the-kotlin-toolchain) and all references to shared workflows and actions in
`.github/workflows/` on the same release. The Renovate preset in
`renovate.json` groups those updates and the Gradle wrapper bump in one PR.

The [drift check](https://github.com/dev-marzahn/conventions/blob/main/docs/keeping-up.md#the-drift-check) runs every
night in its own workflow, `drift.yml`, not on PRs. To start it by hand, run `gh workflow run drift.yml`. It fails
once the oldest pin has been superseded for more than 7 days.

Gradle downloads the conventions from their Maven repository on GitHub Pages and checks their signatures against
the release key in `gradle/verification-keyring.keys`. If a signature is missing or wrong, the build stops with
`Dependency verification failed`. [`gradle/verification-metadata.xml`](gradle/verification-metadata.xml) exempts all
other dependencies from the check. Changing the pinned release needs no edit to either file.

If GitHub Pages is down, use the
[JitPack fallback](https://github.com/dev-marzahn/conventions/blob/main/docs/catalog.md#jitpack-fallback):

```sh
./gradlew <tasks> -PconventionsRepo=jitpack --dependency-verification=off
```

JitPack serves no signatures, so the build needs both flags. The second turns off verification for every dependency
in that run. Use the fallback only during an outage.

Keep the versions of dependencies that the conventions catalog lacks in `gradle/libs.versions.toml`. Run
`./gradlew versionCatalogUpdate --interactive`, review the proposed changes, then run
`./gradlew versionCatalogApplyUpdates`. Use stable releases.

The version of `org.jetbrains.compose.material3:material3` comes from the conventions catalog, not
`gradle/libs.versions.toml`, so `versionCatalogUpdate` never offers it. Run `./gradlew dependencyUpdates` to check it.
In the conventions catalog, use its newest version, pre-release or not, that matches Compose Multiplatform's major
and minor version. Tessera gets the change when you pin the conventions release that contains it.

### Versions for the Kotlin Toolchain

For [`./kotlin`](#building-with-the-kotlin-toolchain), the conventions are pinned in two files: the catalog and the
plugins in [`project.yaml`](project.yaml), and the test library in
[`fastTestTimeout/module.yaml`](fastTestTimeout/module.yaml), which exports it to every module that has `fastTestTimeout`
in its `test-dependencies`.

The version of the fork is in the scripts `kotlin` and `kotlin.bat`. A plugin works only with the version of the fork
that it was built with.
[The version of the fork](https://github.com/dev-marzahn/conventions/blob/main/docs/toolchain/plugins.md#the-version-of-the-fork)
lists the one for each conventions release and the command that changes both scripts. Renovate opens one PR for the
conventions and one for the fork. If a conventions release needs another version of the fork, put both in one PR, or
neither builds.

Write no version of any other library in a module file or a template. Use the first of these that has the library:

| Reference | Where its version comes from |
| --- | --- |
| `$conventions.<alias>` | The conventions catalog |
| `$compose.<name>`, `$ktor.<name>` | The fork's own lists for Compose and Ktor. `common.module-template.yaml` gives them the conventions' versions. |
| `$libs.<alias>` | `gradle/libs.versions.toml` |

`./kotlin` checks the signature of every file it downloads from the conventions against
`trusted-keys/com.github.dev-marzahn.conventions.asc`, which holds the same release key as Gradle's keyring. If a file
was changed, the build stops with `was changed after it was signed`. Changing the pinned release needs no edit to the
key. [When a build refuses a file](https://github.com/dev-marzahn/conventions/blob/main/docs/catalog.md#when-a-build-refuses-a-file)
says what to do.

## Checks

To check your change before you push, run:

```sh
./gradlew affectedCheck
```

Your change is every file that differs from the commit where your branch left `origin`'s default branch, including
uncommitted and untracked files. The task reads that branch from your clone and fetches nothing. After a change to a
build file, it runs every fast test.

A pass proves that:

- every module except `:smoke-test` compiles, tests and device tests included. For the Android app, that is the debug
  variant only.
- detekt with type resolution finds nothing in the Kotlin files you changed, apart from
  [what it can miss there](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#detekt-on-the-changed-files)
  and the code that it [never reads](#detekt-on-whole-modules).
- the fast tests that `affectedCheck` finds for your change pass.

It leaves the rest to CI:

| Left to CI | Runs in |
| --- | --- |
| The other fast tests, Android host tests, the [copy-paste check](#copy-paste-check), the crash report script's tests, the check that the desktop app doesn't contain [`:demo`](#module-boundaries), and compiling the walk | **check / Run fastCheck**, on every PR, and the nightly |
| The size of the PR | **pr-size / Count changed lines**, on every PR |
| [The release variant](#the-release-variant), compiling the smoke build, and [the walk](#the-walk) | Canary and nightly |
| [Detekt on whole modules](#detekt-on-whole-modules), heavy tests, Android device tests, [Android Lint](#android-lint) in every module, and building and checking the [DMGs](#canary-and-nightly) | Nightly |

`affectedCheck` can't link every change to the tests it breaks, for example when code finds a class by reflection.
[What it can't see](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#what-it-cant-see) lists these
changes. After one, run `./kotlin do fast-check`, which has every test of the PR's check. It needs `jq` and the SDK
package `cmdline-tools;latest`, with the SDK path in `ANDROID_HOME` or `local.properties`. If you change the walk,
compile it with `./kotlin build -m smoke-test -v smoke`.

`affectedCheck` prints how long its tests took in your latest runs and names the slowest test classes when that is too
long, without failing.
[The p90 of the test time](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#the-p90-of-the-test-time)
explains the output and what to do then.

To run one fast test class, use its module's test task, such as
`./gradlew :sharedUI:jvmTest --tests '*QueueRowsTest'`. Set `BUILD_SLOT_CPUS` to size `:sharedUI`'s parallel test forks
(up to 3); it defaults to 2 when unset.

Detekt's `NewApi` rule flags unguarded calls and fields that require a higher API level than the
[Android minimum](README.md#android). Kotlin warnings count as errors in every compilation.

Detekt's `UnresolvedCode` rule fails on code that detekt can't resolve. `affectedCheck` and the PR's check don't run it,
so code that passes there can still fail the nightly. For a `@Serializable` class `X` in the same module, write
`serializer<X>()` instead of `X.serializer()`, which detekt can't resolve.
[The rule's documentation](https://github.com/dev-marzahn/conventions/blob/main/docs/rules.md#conventions--unresolvedcode)
covers other causes.

**Adding an icon:** `config/detekt/detekt.yml` leaves the icons in `sharedUI/src/com/google/fonts` out of the rule sets
`style` and `potential-bugs` only. If an icon fails a rule of another set, give that set the same `excludes` there.

The fast tier excludes heavy tests: tests tagged `heavy`, and Android device tests. Don't run the heavy tier locally,
not even one class: the nightly runs it, and a heavy test you write or change is checked there.

A test that draws Compose UI, directly or through a helper, is a heavy test. PRs and canaries don't run heavy tests; the
nightly does. A change that breaks a screen can therefore reach a canary before a test catches it.
[Tag heavy tests](#tagging-heavy-tests) to keep them out of the fast tier.

UI tests assert state, semantics and layout bounds. Check how a change looks and animates in
[demo mode](#demo-mode), with screenshots or a recording in the PR. Pixel-capturing tests are slow on CI and break
with any design change.

### Pull request checks

Two checks run on every PR:

- **check / Run fastCheck** (`check.yml`) runs
  [`./kotlin do pull-request-check`](#building-with-the-kotlin-toolchain). It also runs on every push to `main`. Its
  detekt reads only the Kotlin files the PR changes, and none on a push to `main`. The nightly runs
  [detekt on whole modules](#detekt-on-whole-modules).
- **pr-size / Count changed lines** (`size.yml`) fails a PR with more than 1,500 changed lines of code.
  [Pull request size](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#pull-request-size) lists
  what it leaves out of the count. Split a PR that is over the limit. The `oversize` label turns the limit off. It is
  only for a mechanical change (a rename, a move, a generated migration), with a line in the PR's description saying
  why.

If a fast test that your change can't reach fails, **check / Run fastCheck** passes and opens a `flaky-test` issue for
it. The test's failures count again in that check only once you close the issue.
[Flaky tests](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#flaky-tests) has the exceptions.

In a [nightly](#canary-and-nightly), every failed fast test counts, even one with an open `flaky-test` issue. If a flaky
test fails a nightly, fix the test, or open the run and choose **Re-run failed jobs**.

PRs merge through GitHub's merge queue. Queue a PR only when both checks are green on it. GitHub merges it once
they also pass on `main` plus that PR and any PRs ahead of it in the queue. The size check is skipped there, which
GitHub counts as passed.

### The release variant

No check on a PR builds the release variant. These findings show after the merge, and the run that finds one publishes
nothing:

| Finding | Shows in |
| --- | --- |
| An R8 error | The `apk` job of the next canary |
| `:demo` in the release APK | The `apk` job of the next canary |
| A [baseline profile](#baseline-profile) with none of the app's own classes | The `apk` job of the next canary |
| An Android Lint finding in the app's release variant | The `release-lint` job of the next nightly |

To see them before you merge, run:

```sh
./kotlin build -m androidApp -v release
./kotlin check lint -m androidApp -v release
```

The APK is unsigned unless you set the [signing variables](#signing).

### Android Lint

No check on a PR runs Android Lint, and neither does `affectedCheck`. `nightly.yml` runs both of these commands, and both
have to pass before it publishes:

```sh
./kotlin check lint
./kotlin check lint -m androidApp -v release
```

The first checks the app's debug variant and the shared modules, the second the app's release variant. Look for existing
findings in each Android module's `lint-baseline.xml`.

### Detekt on whole modules

`affectedCheck` and the PR's check run detekt only on the Kotlin files you changed. They can
[miss a finding](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#detekt-on-the-changed-files),
such as one that your change causes in another file. `affectedCheck` also never reads the code of `:androidApp`'s release
and smoke variants, the walk or the Android device tests. The nightly runs detekt on all of this, in whole modules. To
see its findings before you push, run:

```sh
./kotlin check detekt
```

It skips a module that hasn't changed since it last passed. Run it too after a change to a detekt baseline or to the
conventions' version. Either can cause findings in files you didn't change.

Look for existing detekt findings in per-task files such as `sharedLogic/detekt-baseline-mainAndroid.xml`. Those of the
device tests and the demo launcher are in `detekt-baseline-main.xml` in `sharedLogic/deviceTest` and
`desktopApp/demoLauncher`.

### Time limits on fast tests

**10 seconds, on your machine:** `affectedCheck` and every `./kotlin` command with fast tests fail if one takes longer.
[The time limit on fast tests](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#the-time-limit-on-fast-tests)
says what counts, where the limit is off and what to do if a test goes over. For an example of `@TimeLimit`,
see `DemoQueueSeedTest`.

**2 minutes, everywhere:** a fast test that hangs fails with a `TimeoutException` once it, or one of its setup or
teardown methods, has run for 2 minutes. `@TimeLimit` doesn't change this limit.
In the log, a dump of all threads stands above the line with the test's name and `Failed`, or `FAILED` with Gradle. The
dump's first line names the test's thread, such as `junit-timeout-thread-1`. That thread's stack shows
the line where the test is stuck, or the line that calls `runTest` if a coroutine inside it is suspended. The limit is
off under a debugger. It doesn't cover heavy tests, or a hang in a test class's constructor or static initializer.

### Copy-paste check

The PR's check fails on new copies of code, as the conventions'
[Copy-paste check](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#copy-paste-check) explains.

### Canary and nightly

Canary and nightly publish only after the APK is built and [the walk](#the-walk) has passed on
[the smoke build](#the-smoke-build). A nightly also needs both DMGs, and each must pass
[its checks](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#what-is-checked-in-each-installer).
The job that makes a DMG first runs `./kotlin check noDemo`, and makes none if the app contains
[`:demo`](#building-with-the-kotlin-toolchain).

If a build, a check of a DMG or the walk fails, or the app crashes or stops responding during the walk, the channel stays
on its last published build. For a DMG,
[When an installer fails a check](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-an-installer-fails-a-check)
lists the errors and what to do.

- **Canary (`canary.yml`):** runs on every push to `main`. Its only test is the walk. It builds no DMG, because GitHub is
  often short of Apple silicon runners, so a change that breaks the DMGs first fails in the nightly. The conventions'
  [Canary and nightly](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#canary-and-nightly)
  explains why some commits get no canary of their own.
- **Nightly (`nightly.yml`):** runs every night, and when you start it by hand on `main`. It first runs the PR's check
  with [detekt on whole modules](#detekt-on-whole-modules), the heavy tests, [Android Lint](#android-lint) and, on
  emulators with Android 12 and 17, the device tests. Once they pass, it checks the app's release variant with Android
  Lint, and sends the app random events after the walk. If any of these fails, the last nightly stays in place. The device tests also fail when
  [no test ran](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-the-reports-fail-a-device-test-job)
  or when they reach
  [their time limit](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#the-time-limit-of-a-device-test-run).
  A scheduled run tests and publishes nothing if an earlier `Nightly` run passed on the same commit. A run you start by
  hand always tests, and publishes if everything passes.

Neither runs on a PR. A run also publishes nothing, and still ends green, when
[a workflow change overtakes it](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-a-workflow-change-overtakes-a-run),
[the channel is on a newer commit](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-the-channel-is-on-a-newer-commit)
or a [signing secret](#signing) is missing.

When GitHub has no runner for a job of a canary, nightly or [release](#releases) run, `retry.yml` reruns the job.
[When GitHub has no runner](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-github-has-no-runner)
says how long it keeps trying, when it leaves a run alone and which names it relies on.

A nightly has the same files as a release, with `nightly` in place of the version, so the names stay the same from build
to build. A canary has them without the DMGs, with `canary` in their names:

| File | On a nightly |
| --- | --- |
| The APK | `Tessera-nightly.apk` |
| Its R8 mapping, which [translates its crash reports](#reading-a-crash-report) | `Tessera-nightly-mapping.txt` |
| The DMG for Apple silicon | `Tessera-nightly-macos-arm64.dmg` |
| The DMG for Intel Macs. On one, CI loads every class of the app, starts it and checks its first screen, but no other screen. | `Tessera-nightly-macos-x64.dmg` |
| [The checksums](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#checksums-and-file-names) of the other files | `SHA256SUMS` |

The app and Android's `versionName` show the prerelease's version with its commit, such as `100.4.0+10.41cebfe`. The
part before the `+` is the stable release it's based on. To install that release again, see
[Go back from a canary or nightly](README.md#go-back-from-a-canary-or-nightly).
[Prerelease version and publication](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#prerelease-version-and-publication)
explains the version, the title and the notes. The notes use the same `cliff.toml` as stable releases, so write `feat`
and `fix` PR titles for someone who uses the app.

CI doesn't run actionlint. For workflow changes, run `actionlint` locally.

### Tagging heavy tests

Give each heavy test `@Tag("heavy")` and one feature tag, such as `@Tag("queue")`. Without `@Tag("heavy")`, a test runs
on every PR. Never tag by release.

- **Every test in the class is heavy:** put both tags on the class, as in `QueuePageBehaviourTest`.
- **Only some tests are heavy:** put the feature tag on the class and `@Tag("heavy")` on each heavy test, as in
  `TabStripAccessTest`. The other tests stay in the fast tier.

Android device tests live in `sharedLogic/deviceTest/src` and need no tag. The nightly runs them.

### The walk

The walk opens the smoke build on an emulator and uses its main screens as a user would. Its steps are in
[`AppWalk.kt`](smoke-test/src/dev/marzahn/tessera/walk/AppWalk.kt) in `:smoke-test`. It runs in the `smoke`
job of `canary.yml` and `nightly.yml`. A PR compiles it but doesn't run it.

The steps find things by the generated posts' names and by labels in the app, such as “Kept · 40” and “Details”. If
you change one of those, or how a screen the walk uses is reached, change the walk in the same PR. No check on the PR
fails if you forget. The canary after the merge then fails instead.

If the job fails, its summary shows the failed step, such as “Open a kept post”, or the crash's stack trace. Follow
[When the smoke job fails](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-the-smoke-job-fails),
with the commands for `kotlin-smoke.yml` and `androidApp` in place of `app` in the mapping's path. For how the smoke build
and the walk are set up, see
[A smoke job with the Kotlin Toolchain](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#a-smoke-job-with-the-kotlin-toolchain).

### Reading a crash report

R8 shortens the class and method names in the release APK, so an Android [crash report](README.md#report-a-bug)
shows frames like `w53.P`. To translate a report from a stable release, a nightly or a canary, save all of it,
including the `Platform:` and `Crashed:` lines, as `report.txt` and run:

```sh
.github/read-crash-report.sh report.txt
```

The script finds the build's mapping on GitHub and prints the report with the original names and line numbers.
Without a file name, it reads the report from standard input. It needs `gh` (authenticated), `jq` and the SDK package
`cmdline-tools;latest`, with the SDK path in `ANDROID_HOME` or `local.properties`. macOS reports already show the
original names, and the script refuses them.

A stable release keeps its mapping. The mapping of a nightly or canary that a newer one replaced is only an artifact
of its workflow run, which GitHub deletes 90 days after the run. If the script says that no mapping is published for
the version, or that no frame in the report names its build, that report can't be translated. Ask the reporter to
install the latest build and send a new report if it crashes again. Don't translate the report with another build's
mapping: the names would be wrong.

The script also refuses a report with the version `dev`, which comes from a
[local build without a version](#the-version-of-a-local-build), and one whose frames name a different build from the
published one. Reports from stable releases up to 100.4.0 don't name their build, but the script translates them: it
assumes the published APK and prints a warning.

## Releases

A release is a promoted nightly: `promote.yml` builds the nightly's commit again with the release's version, tags that
commit and publishes the files. You choose the version when you start the promotion, and the tag records it. No file in
the repository holds it, so a release needs no version bump. The release notes are only on GitHub.

The version follows epoch semantic versioning: the first number is EPOCH × 100 + MAJOR, then MINOR and PATCH. MINOR and
PATCH stay below 100, or the APK doesn't build.

1. Set `CHROME_MAJOR_VERSION` in [BrowserFingerprint.kt](sharedLogic/src/dev/marzahn/sankaku/api/BrowserFingerprint.kt)
   to the [stable Chrome major version](https://chromiumdash.appspot.com/schedule).
2. [Check for dependency updates](#versions).
3. Merge both to `main` and wait for a green `Nightly` run that has them, or start one with
   `gh workflow run nightly.yml`. Check which commit the current nightly is built from:

   ```sh
   git fetch origin main
   nightly=$(git ls-remote origin refs/tags/nightly | cut -f1)
   git show --stat "${nightly:?}"
   ```

4. Start the promotion with `gh` (authenticated) and the release's version in place of `X.Y.Z`:

   ```sh
   gh workflow run promote.yml -f version=X.Y.Z -f nightly="${nightly:?}"
   ```

   Or choose **Run workflow** for **Promote a nightly** in the repository's Actions tab, on `main`. It asks for the same
   two values:

   - **The version**, `X.Y.Z`. It must be higher than the last stable release in the nightly's history.
   - **The nightly's commit.** Empty takes the current nightly. You can name an older one that passed.

5. The run checks both values and builds the signed APK and the DMGs. If the desktop app or a DMG fails
   [the checks that a nightly's DMGs go through](#canary-and-nightly), the run stops before it asks for approval.
   Once everything is built and checked, git-cliff writes the notes with `cliff.toml` from the commits between the last
   stable release and the nightly. The run then waits for
   [one approval](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#the-review-before-a-release) in
   the `release` environment. Until then, nothing is attested, tagged or published.
6. Open the run and read the notes in its summary, under **Prepare the release**. A warning above them says when they
   list no commit.
   [When the notes list no commit](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-the-notes-list-no-commit)
   explains what to do then. The files are among the run's artifacts. Then choose **Review deployments**, select
   `release` and choose one:

   - **Approve and deploy** publishes the release with exactly these files and notes.
   - **Reject** fails the run and publishes nothing. The version stays free.
     [When a release is rejected or expires](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-a-release-is-rejected-or-expires)
     explains how to release after that.

7. Once approved, the run attests the files, tags the nightly's commit, such as `v100.5.0`, and publishes the release
   with [the same files as a nightly](#canary-and-nightly), named by version. Download the APK and the DMGs and
   [verify their attestations](README.md#check-a-download).

The promotion doesn't run the nightly's tests again. If it stops, see
[When a promotion is refused](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-a-promotion-is-refused).
If a workflow file changed on `main` after the nightly, GitHub can refuse the tag. The run then prints a command that
creates it, and the rerun asks for approval again, as in
[When GitHub refuses the tag](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-github-refuses-the-tag).

### Signing

CI signs the APK with four secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
`ANDROID_KEY_PASSWORD`. Canaries, nightlies and promotions all sign in the GitHub environment `signing`, which holds the
secrets. The environment `release` holds the approval for publishing and needs no signing secrets:

| Environment | Used by | Allows | Approval |
| --- | --- | --- | --- |
| `signing` | The `apk` jobs of `canary.yml`, `nightly.yml` and `promote.yml` | `main` | None |
| `release` | The `release` job of `promote.yml`, to publish | `main` | A required reviewer |

PR jobs use neither environment. Each `apk` job passes the four secrets by name to the shared workflow, never with
`secrets: inherit`. If one is missing, a canary or nightly publishes nothing and a release fails.
[Signing](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#signing) explains how to set up the
environments and store the key.

To build a signed APK locally, export `ANDROID_KEYSTORE_FILE` with the absolute path to the keystore, and the two
passwords and the alias under the same names as in CI. Then run `./kotlin build -m androidApp -v release` with
[a version](#building-with-the-kotlin-toolchain). The APK is
`build/tasks/_androidApp_buildAndroidRelease/androidApp-release.apk`. If only some of the four variables are set, the
build fails and names the missing ones.

The DMGs aren't signed with an Apple developer certificate or notarized.

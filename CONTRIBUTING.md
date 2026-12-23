# Contributing

For bug reports and feature requests, see the [README](README.md#report-a-bug).
Pull requests merge through a [merge queue](#checks).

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
`./gradlew :androidApp:assembleDebug -Ptessera.signedDebug=true`. That signs the debug APK with the release signing
configuration instead of the debug key, so `adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk`
updates the installed app in place.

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

### Demo mode

`./gradlew :desktopApp:runDemo`, or a debug APK launched with `--ez demo true`, shows generated posts and books for test
runs and screenshots. The `:demo` module answers Sankaku requests inside the app and keeps sign-in, favourites, votes
and follows in memory until you quit. Save stores nothing, and “Open in browser” opens the real site.

The books are made of the generated images and GIF. A tag search in Books finds each book with a page that has the
tag: `filler` finds all of them, `animated` only one. Recommended posts, book series, “Continue reading” and
“From the book” are empty, and favouriting a book fails.

To regenerate the bundled media, run `demo/generate-media.sh` with the path to an OFL font such as Noto Sans as its
argument. You need FFmpeg with the `drawtext` filter and the `libx264` and `aac` encoders. The script deletes the
contents of `demo/src/media/demo/` before generating the files.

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

`-S` stops the running app first. Without `seedQueue`, the queue starts empty:

```sh
adb install -r androidApp/build/outputs/apk/smoke/androidApp-smoke.apk
adb shell am start -S -n dev.marzahn.tessera/dev.marzahn.sankaku.MainActivity --ei seedQueue 40
```

## Baseline profile

The release APK contains a baseline profile, so Android can compile the code of a cold start to the queue page ahead
of time. The profile is recorded in
[`cold-start.txt`](androidApp/src/release/baselineProfiles/cold-start.txt). Record it again when you change, rename
or move code that runs between launch and the queue page. The build ignores entries that no longer match the code
and doesn't tell you what the profile misses.

You need `adb` on your `PATH` and a running emulator with Android 13 or newer, without Tessera installed. If more
than one device is connected, set `ANDROID_SERIAL` to the emulator's serial. Then run:

```sh
./gradlew :androidApp:assembleDebug :androidApp:assembleRelease -Ptessera.recordProfile=true
androidApp/record-profile.sh
```

`tessera.recordProfile` builds the release APK without R8 and signs it with the debug key, so that the script can
install it over the debug APK and record the original names. Use the property only for recording: `releaseApk` and
`release` fail while it's set.

The script turns on airplane mode, [seeds heavy use](#demo-mode), starts the app cold several times and rewrites
`cold-start.txt`. It then uninstalls Tessera and turns airplane mode off. Check that a release build accepts the new
profile, then commit the file:

```sh
./gradlew :androidApp:assembleRelease
```

This build fails if the APK's profile has none of the app's own classes. The [release build](#the-release-build) on a
PR fails then too.

## No live checks

Nothing in this repo runs automated requests against Sankaku's servers: no discovery runs, surveys or probes.
[The walk](#the-walk) uses generated posts in an app without internet permission. Cover an endpoint
change with tests on Ktor's `MockEngine`, and check the app itself in demo mode.

## Module boundaries

- Keep `:sharedLogic` free of Compose dependencies.
- Put shared screens in `:sharedUI`. Only `ui/theme` and `ui/components` may opt in to
  `ExperimentalMaterial3ExpressiveApi`; use those components in screens to isolate changes to the experimental API.
- `:desktopApp` and `:androidApp` host the UI and start Koin: they call `startKoin` with `:sharedUI`'s
  `appModules`. Both apps enable the Koin compiler's `strictSafety` graph checks. `:sharedUI` leaves `strictSafety`
  off and never starts Koin outside its tests.
- [The smoke build](#the-smoke-build) (`androidApp/src/smoke`) and `:desktopApp:runDemo` are always in demo mode. The
  debug APK (`androidApp/src/debug`) starts in it only with `--ez demo true`. The release APK and the DMG never do:
  `check` fails if the classpath of either contains `:demo`. Desktop tests also use the `demoLauncher` source set.

## API rules

- Set endpoint-specific Sankaku headers in [`apiRequest`](sharedLogic/src/commonMain/kotlin/dev/marzahn/sankaku/api/Request.kt).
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
  - On the queue page, a source's row on screen loads the first page of its search and the previews it shows, unless
    the source already has a preview for that search. Rows for Books searches load nothing, nor do rows for searches
    with nothing besides order, rating and `-fav:` tags, such as Popular, Top or an empty search.
  - While Following is in the queue, opening the queue page loads Following's first page for the Following line.
    Turning G only on or off while the page is open loads it again.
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

Someone can go back from a canary or nightly to the stable release it's based on, or to any older version on a Mac,
and that build has to read the file. Its next save drops only the fields it doesn't know.

## Versions

Pin the [dev-marzahn/conventions](https://github.com/dev-marzahn/conventions) catalog and plugins
in [`settings.gradle.kts`](settings.gradle.kts). Keep both Gradle pins and all shared workflow and signing action
references in `.github/workflows/` on the same release. The Renovate preset in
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

Keep Tessera-specific versions in `gradle/libs.versions.toml`. Run `./gradlew versionCatalogUpdate --interactive`,
review the proposed changes, then run `./gradlew versionCatalogApplyUpdates`. Use stable releases.

The version of `org.jetbrains.compose.material3:material3` comes from the conventions catalog, not
`gradle/libs.versions.toml`, so `versionCatalogUpdate` never offers it. Run `./gradlew dependencyUpdates` to check it.
In the conventions catalog, use its newest version, pre-release or not, that matches Compose Multiplatform's major
and minor version. Tessera gets the change when you pin the conventions release that contains it.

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
  and the code that only [`detektNonDebug`](#detekt-outside-the-debug-variant) covers.
- the fast tests that `affectedCheck` finds for your change pass, except the test classes that the output lists as
  left to the pull request's checks.

It leaves the rest to CI:

| Left to CI | Runs in |
| --- | --- |
| The other fast tests, Android host tests, detekt on whole modules, the [copy-paste check](#copy-paste-check), and compiling the smoke build and the walk | **Build and unit tests**, on every PR |
| The release variant with its Android Lint, and `detektNonDebug` | [The release build](#the-release-build), on every PR |
| [The walk](#the-walk) | Canary and nightly |
| Heavy tests, and Android Lint in every module | Nightly |

`affectedCheck` can't link every change to the tests it breaks, for example when code finds a class by reflection.
[What it can't see](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#what-it-cant-see) lists these
changes. After one, run `./gradlew check`, which runs all fast tests. If you change the walk, compile it with
`./gradlew :smoke-test:compileSmokeSources`.

To choose tests, `affectedCheck` adds up the times in `test-durations.txt` and stops at about 20 seconds. Tests you
add or change always run. Record the times again after you add, rename or move many test classes, or make some much
slower or faster. Run `./gradlew recordTestDurations` while your machine is otherwise idle, and commit the file.

To run one fast test class, use its module's test task, such as
`./gradlew :sharedUI:jvmTest --tests '*QueueRowsTest'`. Set `BUILD_SLOT_CPUS` to size `:sharedUI`'s parallel test forks
(up to 3); it defaults to 2 when unset.

`./gradlew check` runs the fast tests and detekt with type resolution. Detekt's `NewApi` rule flags unguarded calls
that require a higher API level than the [Android minimum](README.md#android).
Kotlin warnings count as errors in every compilation. The fast tier excludes heavy tests: JUnit 5 tests tagged
`e2e`, `ui` or `screenshot`, and Android device tests. Don't run the heavy tier locally, not even one class: the
nightly workflow runs `heavyHostTest` and `heavyDeviceTest`, and a heavy test you write or change is checked there.

A test that draws Compose UI, directly or through a helper, is a heavy test. PRs and canaries don't run heavy tests; the
nightly does. The one exception is a PR that [triggers `nightly.yml`](#canary-and-nightly). A change that breaks a
screen can therefore reach a canary before a test catches it. [Tag heavy tests](#tagging-heavy-tests) to keep them out
of the fast tier.

UI tests assert state, semantics and layout bounds. Check how a change looks and animates in
[demo mode](#demo-mode), with screenshots or a recording in the PR. Pixel-capturing tests are slow on CI and break
with any design change.

`ci.yml` runs on every PR (`pull_request`), on every group of PRs in the merge queue (`merge_group`) and when you
start it by hand (`workflow_dispatch`). Its one job, **Build and unit tests**, tests the crash report script and runs
`./gradlew check assemble -x :androidApp:assembleRelease`.

PRs merge through GitHub's merge queue. A PR enters the queue once its required checks pass. GitHub merges it once
they also pass on `main` plus that PR and any PRs ahead of it in the queue. Queue a PR only when both
**Build and unit tests** and the [release build](#the-release-build) are green on it.

### The release build

`release-build.yml` runs on every PR and on every group of PRs in the merge queue. Its check,
**release / Build the release variant**, builds the release APK with `releaseApk`, then runs `detektNonDebug` even if
the build failed. It signs the APK with a throwaway key and needs no secret, so it also works on PRs from forks. It
fails on:

- a compile error in code that only the release variant has, in `androidApp/src/release`
- an R8 error, such as a class missing after a dependency update
- an Android Lint finding in the app's release variant
- a [baseline profile](#baseline-profile) with none of the app's own classes
- a signing mistake, such as an APK without the throwaway key's signature
- a detekt finding in [the code that `check` leaves out](#detekt-outside-the-debug-variant)

The job doesn't start the app. A crash that only the shrunk app has shows in [the walk](#the-walk).

To build the same variant locally, run `./gradlew :androidApp:assembleRelease`. The APK is unsigned unless you set the
[signing variables](#signing).

### Android Lint

Neither `affectedCheck` nor `check` runs Android Lint. On a PR, the [release build](#the-release-build) runs it on the
app's release variant. To run it yourself, use `./gradlew lint`. It checks the debug and release app variants and the
shared modules' Android targets. Look for existing findings in each Android module's `lint-baseline.xml`.

`nightly.yml` and `release.yml` call `android-lint.yml`, which runs `./gradlew lint detektNonDebug`. Both tasks
must pass before either workflow builds the APK or DMG. A finding in a shared module can show there first.

### Detekt outside the debug variant

`check` leaves out detekt on `:androidApp`'s release and smoke variants, on `:smoke-test` and on the Android device
tests. `detektNonDebug` covers them all. If you change release-only or smoke-only code, the walk or a device test, run
it before you push:

```sh
./gradlew detektNonDebug
```

Look for existing detekt findings in per-task files such as `sharedLogic/detekt-baseline-mainAndroid.xml`.

### Time limits on fast tests

**10 seconds, on your machine:** `affectedCheck` and `recordTestDurations` fail if a fast test takes longer, including
its `@BeforeEach` and `@AfterEach` methods. The test still runs to its end, and the error gives its time. The limit is
off on CI, where the environment variable `CI` is `true`, and in `check`. It counts elapsed time, so a test close to
the limit can fail because your machine is busy. If a test goes over:

1. Run the same task again when no other build is running.
2. If the test is still over, make it faster.
3. If you can't, raise its limit: put `@TimeLimit(seconds = 40)` from `dev.marzahn.conventions.testing` on that test, as
   in `DemoQueueSeedTest`. The annotation doesn't compile in `src/commonTest`. Move such a test to `src/jvmTest` first,
   where it runs on the JVM only.

The error also suggests `@Tag("heavy")`. Don't use it: Tessera's heavy tests have [their own tags](#tagging-heavy-tests).

**2 minutes, everywhere:** a fast test that hangs fails with a `TimeoutException` once it, or one of its setup or
teardown methods, has run for 2 minutes. `@TimeLimit` doesn't change this limit.
Above the test's `FAILED` line, the log has a dump of all threads under the test's name (for `@BeforeAll`, only the
class's) and `STANDARD_OUT`. The dump's first line names the test's thread, such as `junit-timeout-thread-1`. That
thread's stack shows the line where the test is stuck, or the line that calls `runTest` if a coroutine inside it is
suspended. The limit is off under a debugger. It doesn't cover heavy tests, or a hang in a test class's constructor or
static initializer.

### Copy-paste check

`check` also runs `cpdCheck`, the [copy-paste check](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#copy-paste-check).
It fails on repeated blocks of 17 or more Kotlin tokens in a module's main sources that aren't in its baseline.
Check the files and lines in the error. Remove new copies. If you renamed a file and the same copies have different
paths, run `./gradlew cpdBaseline`. This replaces each module's `config/cpd/baseline.txt`
with all current matches. Review the diff before committing so you don't accept unrelated copies.

### Canary and nightly

Canary and nightly publish only after [the walk](#the-walk) has passed on [the smoke build](#the-smoke-build). If the
walk fails, or the app crashes or stops responding during it, the channel stays on its last published build.

- **Canary (`canary.yml`):** builds the newest `main` and doesn't wait for heavy tests. A push to `main` replaces the
  build that is waiting and never cancels the one that is running, so some commits get no canary of their own.
- **Nightly (`nightly.yml`):** also sends the app random events after the walk. It runs `./gradlew heavyHostTest`
  for tagged JVM and Android host tests and `./gradlew heavyDeviceTest` on an emulator. If the random events, either
  test task, Lint or `detektNonDebug` fails, the workflow leaves the last nightly in place. Scheduled and manual runs
  skip the walk, heavy tests, Lint, `detektNonDebug` and packaging only if the `nightly` tag points to the run's
  commit and the uploaded APK, DMG and R8 mapping all carry that commit's SHA in their labels.

A PR that changes a file listed under either workflow's `pull_request.paths` runs that workflow without the walk and
without publishing. For example, changing `package-prerelease.yml` triggers both. Canary tests concurrency and packages
the apps; Nightly runs heavy tests, Lint and `detektNonDebug` before packaging.

When GitHub has no runner for a job of a Canary, Nightly or release run, it cancels the job and the run publishes
nothing. `retry.yml` starts when such a run ends and reruns the failed jobs and the jobs that depend on them.
[When GitHub has no runner](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-github-has-no-runner)
lists when it leaves a run alone. To read whether a run was rerun, or why not, open the summary of the
`Retry unacquired jobs` run that followed it, or its log if that run failed. `retry.yml` lists the three workflows by
their `name:`, so rename one in both places.

The shared `publish-prerelease.yml` workflow moves the channel's tag (`canary` or `nightly`) to the build commit and
replaces that channel's GitHub prerelease. Each prerelease has the APK, the DMG and the APK's R8 mapping, which
[translates its crash reports](#reading-a-crash-report). File names stay the same, for example `Tessera-canary.apk`
and `Tessera-canary-mapping.txt`. A title like
`Canary 100.4.0+10` means ten commits after `v100.4.0`. The app and Android's `versionName` show
`100.4.0+10.41cebfe`, from `prerelease-version.yml`. The notes show what's new since the previous build of that
channel and everything since the last stable tag, with compare links. Both lists use the same `cliff.toml` as stable
releases, so write `feat` and `fix` PR titles for someone who uses the app.

To build with that label locally, pass `-Ptessera.versionLabel=100.4.0+10.41cebfe`. Android's `versionCode` and the
DMG's version come from the catalog.

CI doesn't run actionlint. For workflow changes, run `actionlint` locally. If you change `canary.yml`, also run
`bash .github/test-canary.sh`, which checks its concurrency settings.

### Tagging heavy tests

Give each heavy JUnit 5 test one kind tag (`e2e`, `ui` or `screenshot`) and one feature tag, such as `queue`. Never
tag by release.

- **Every test in the class is heavy:** put both tags on the class, for example `@Tag("ui")` and `@Tag("queue")` as in
  `QueuePageBehaviourTest`.
- **Only some tests draw:** put the feature tag on the class and `@Tag("ui")` on each test that draws, as in
  `TabStripAccessTest`. The other tests stay in the fast tier.

Android device tests live in `src/androidDeviceTest` and need no tag. They run as part of `heavyDeviceTest`.

### The walk

The walk opens the smoke build on an emulator and uses its main screens as a user would. Its steps are in
[`AppWalk.kt`](smoke-test/src/main/kotlin/dev/marzahn/tessera/walk/AppWalk.kt) in `:smoke-test`. It runs in the `smoke`
job of `canary.yml` and `nightly.yml`. A PR builds it but doesn't run it.

The steps find things by the generated posts' names and by labels in the app, such as “Kept · 40” and “Details”. If
you change one of those, or how a screen the walk uses is reached, change the walk in the same PR. No check on the PR
fails if you forget. To run the walk before you merge, push your branch and start a canary dry run, which publishes
nothing:

```sh
gh workflow run canary.yml --ref "$(git branch --show-current)" -f dry_run=true
```

If the job fails, its summary shows the failed step, such as “Open a kept post”, or the crash's stack trace, and lists
the commits since the channel's last published build. The run's artifact `smoke-canary-api-37.0` or
`smoke-nightly-api-37.0` has the logs, and the R8 mapping if the app was built. To read them, follow
[When the smoke job fails](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#when-the-smoke-job-fails),
with `androidApp` in place of `app` in the mapping's path. For how the smoke build and the walk are set up, see
[The smoke build](https://github.com/dev-marzahn/conventions/blob/main/docs/plugins.md#the-smoke-build).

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

The script also refuses a report whose frames name a different build from the published one, such as a local build.
Reports from stable releases up to 100.4.0 don't name their build either, but the script translates them: it assumes
the published APK and prints a warning.

## Releases

The version is `tessera` in `gradle/libs.versions.toml`, used by both apps. It follows epoch semantic versioning: the
first number is EPOCH × 100 + MAJOR, then MINOR and PATCH. The APK's `versionCode` is first × 10000 + MINOR × 100 +
PATCH, so MINOR and PATCH stay below 100.

1. Set `CHROME_MAJOR_VERSION` in [BrowserFingerprint.kt](sharedLogic/src/commonMain/kotlin/dev/marzahn/sankaku/api/BrowserFingerprint.kt)
   to the [stable Chrome major version](https://chromiumdash.appspot.com/schedule).
2. [Check for dependency updates](#versions).
3. Set the `tessera` version. In the shell, set `version` to that number without the `v` prefix.
4. From a full checkout with tags and `npx` installed, regenerate `CHANGELOG.md` with [git-cliff](https://git-cliff.org):
   `.github/changelog.sh --tag "v${version:?}" > CHANGELOG.md`. Run `.github/changelog.sh` without arguments
   to preview Unreleased. Never edit the file by hand. The script reads the notes through `100.1.0` from the
   `v100.1.0` tag. Commit the result with the version bump as `chore(release)`.
5. Merge that to `main` and wait for a green `Nightly` run on that commit (or run the `Nightly` workflow by hand on
   `main` for a same-day release). Verify that the latest green `nightly` prerelease points to the release commit
   with `gh` (authenticated) and `jq` installed:

   ```sh
   git fetch origin main
   nightly=$(.github/nightly-commit.sh dev-marzahn/tessera)
   git show --stat "${nightly:?}"
   ```

   If the commit matches, tag it:

   ```sh
   git tag -a "v${version:?}" "${nightly:?}" -m "Tessera $version" && git push origin "v$version"
   ```

6. The tag starts `release.yml`. It checks that the tagged commit matches the latest green `nightly` prerelease, checks
   the tag against the catalog and the changelog, builds the DMG, and builds the signed APK once the `release`
   environment is approved. Download both builds and [verify their attestations](README.md#check-a-download).

### Signing

In CI, the `apk` job in `package-prerelease.yml` uses the `canary` environment for both canary and nightly builds.
The `apk` job in `release.yml` uses `release`. PR jobs use neither environment. In each environment, set four secrets
for the [shared Android signing action](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#signing):
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.

Pass all four to the action in its step's `env`. The action decodes the keystore and exports only
`ANDROID_KEYSTORE_FILE` to the steps after it. A step that builds a signed APK also needs
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` in its own `env`, set from the same
secrets. Without them, the build fails and names the missing variables. Set these three only on the action's step and on
the step that builds the signed APK, never on the job.

To build locally, run `./gradlew releaseApk` for the APK, `./gradlew releaseMac` for the DMG or `./gradlew release`
for both. Before building the APK, export `ANDROID_KEYSTORE_FILE` with the absolute path to the keystore instead of
`ANDROID_KEYSTORE_BASE64`. Export the two passwords and the alias under the same names as in CI. Leave
`tessera.recordProfile` unset; it's only for [recording the baseline profile](#baseline-profile).

To notarize the DMG, set both `tessera.mac.signingIdentity` and `tessera.mac.notaryProfile` in
`~/.gradle/gradle.properties`. Leave both unset to skip notarization.

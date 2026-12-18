# Contributing

Bug reports and feature requests are welcome as [issues](../../issues/new/choose), through the bug and feature forms.
Every pull request needs the `build` check green before it merges.

The repository, modules and Kotlin packages keep the old working name `sankaku`; the app is Tessera.

## Prerequisites

- A JDK. Gradle downloads JDK 25 for its daemon if needed (`gradle/gradle-daemon-jvm.properties`).
- The Android SDK, with its path in `local.properties` (`sdk.dir=…`). The Android targets compile in every build.

## Running

```sh
./gradlew :desktopApp:run
```

- `-Dsankaku.sample=true` opens the compatibility sample for the Material 3 Expressive components.
- `-Dsankaku.debug.expireAccessToken=true` replaces the stored access token with an invalid one on launch, so the next
  request gets a 401 and refreshes.
- `-Dsankaku.debug.safeOnly=true` holds G only on for the run: `rating:s` replaces any rating tag in every search,
  also when signed in. Use it for test runs and screenshots.
- `-Dsankaku.debug.crash=ui` crashes the window 3 s after the app shows; the next launch shows "Tessera closed
  unexpectedly". Use it with `-Dsankaku.debug.dataDir`. `thread` fails a background thread instead, which leaves the
  desktop app running and so isn't recorded.

### Demo mode

`./gradlew :desktopApp:runDemo`, or a debug APK launched with `--ez demo true`, starts on twelve generated demo
posts and never connects to Sankaku. The `:demo` module answers every request inside the app. Signing in, favourites,
votes and follows go to a fake that forgets them, and nothing is stored, so every launch starts the same way. Use it
for test runs and screenshots that don't need the live server. Books and recommendations are empty, Save keeps
nothing, and "Open on Sankaku" still opens the real site. `demo/generate-media.sh <font>` makes the media
again, with an OFL font such as Noto Sans.

## Smoke test

`:cli` runs the login flow and every API discovery step against the live API, prints a table, and exits non-zero on
any failure. Run it before and after changing any endpoint, and first when the app breaks.

1. Copy `.env.example` to `.env.local` and fill in a dedicated test account.
2. `./gradlew :cli:run`

Discovery steps compare the response with `docs/api-recorded.json`; a missing entry is recorded on the first run.
`--args=--rerecord` overwrites the entries after an intended change, `--args=--slow` adds the one-hour expired-URL
check, and `--args=--android` sends the Android app's User-Agent and client hints instead of the desktop's. The table
and the JSON key shapes of each response go to `cli/out/`. Output never contains tokens or user fields.

Steps 16 and 17 keep a ledger between runs outside the repository, in `~/.sankaku-cli/feed-ledger.json` (or
`SANKAKU_FEED_LEDGER`): keyset cursors that later runs replay to see how long a cursor stays valid.

## Module boundaries

- `:sharedLogic` has no Compose dependency, so `:cli` runs the exact code the app uses. It compiles with warnings as
  errors.
- `:sharedUI` holds all UI. Only `ui/theme` and `ui/components` may opt in to `ExperimentalMaterial3ExpressiveApi`;
  screens use the components from there, so a pre-release signature change breaks few files.
- `:desktopApp` and `:androidApp` only start the app, Koin included: they call `startKoin` with `:sharedUI`'s
  `appModules`. The Koin compiler checks an app's graph on every build (strict safety), so that compile is never
  cached; `:sharedUI` keeps strict safety off and never starts Koin outside its tests, so its compiles stay cached.
- `:demo` holds demo mode. Only the debug APK (`androidApp/src/debug`) and `:desktopApp:runDemo` (the `demoLauncher`
  source set) include it; `check` fails if the release APK's or the DMG's classpath contains it.

## API rules

- Endpoint-specific headers are set only by `apiRequest` in `sharedLogic/.../api/Request.kt`. The one exception is
  `probe`, which only `:cli` uses.
- Never send the V2 header set on post requests: it strips `file_url` and `sample_url`.
- Bearer tokens go only to `sankakuapi.com`. Auth calls (login, exchange, refresh) use the auth client, which has no
  `Auth` plugin.
- Never print or log tokens, passwords, user fields, ids, md5s or query strings.
- No load on Sankaku beyond what the user asked for: every request goes through the rate limiter, nothing polls, a
  background tab doesn't load, and API calls aren't retried automatically. The exceptions: when the network comes
  back, the shown tab retries once the loads that failed because Sankaku couldn't be reached; the outbox's
  favourites, votes and follows are sent at launch and whenever the connection may be back, one round at a time that
  stops at the first that must wait; and a grid page that ran past Sankaku's search-time limit (408) is asked once
  more before it shows its error.
- A network error, timeout, 403, 429 or 5xx never signs the user out, and a token refresh happens only inside
  `AuthSession`'s mutex.

## Versions

- Exact versions live only in `gradle/libs.versions.toml`.
- Every library uses its newest stable release, except `org.jetbrains.compose.material3:material3`: the newest
  pre-release with the same minor version as Compose Multiplatform.
- Update with `./gradlew versionCatalogUpdate --interactive`, then `./gradlew versionCatalogApplyUpdates`.

## Checks

Tests are split into a fast tier and a heavy tier, using JUnit 5 `@Tag`:

- **PR (`ci.yml`):** `./gradlew build -x :androidApp:assembleRelease` — compiles every module for every target, runs
  lint, and runs the fast tier (`check` excludes tests tagged `e2e`, `ui` or `screenshot`, and runs no emulator,
  browser, Docker or live network).
- **Canary (`canary.yml`):** publishes on every merge to `main`, before the heavy tests.
- **Nightly (`nightly.yml`):** the scheduled run publishes only after `./gradlew heavyTest` passes: every module's
  heavy tests (JVM and Android host/unit tests tagged `e2e`, `ui` or `screenshot`) plus Android device tests on an
  emulator. A failed run leaves the last green nightly in place.

Canary and nightly pin both shared workflows to a release tag of
[dev-marzahn/release-workflows](https://github.com/dev-marzahn/release-workflows). To upgrade, review the changes
between tags and update all four `uses` references in `canary.yml` and `nightly.yml` in one pull request.

The shared `publish-prerelease.yml` workflow moves the channel's tag (`canary` or `nightly`) to the build commit and
replaces that channel's GitHub prerelease. File names stay the same, for example `Tessera-canary.apk`. A title like
`Tessera canary 100.4.0+10 (41cebfe)` means ten commits after `v100.4.0`. The app and Android's `versionName` show
`100.4.0+10.41cebfe`, from `prerelease-version.yml`. The notes show what's new since the previous build of that
channel and everything since the last stable tag, with compare links. Both lists use the same `cliff.toml` as stable
releases, so write `feat` and `fix` PR titles for someone who uses the app.

To build with that label locally, pass `-Ptessera.versionLabel=100.4.0+10.41cebfe`. Android's `versionCode` and the
DMG's version still come from the catalog.

Tag a new heavy test class with one kind tag — `@Tag("e2e")`, `@Tag("ui")` or `@Tag("screenshot")` — and one feature
tag (for example `@Tag("queue")`, `@Tag("viewer")`, `@Tag("grid")`, `@Tag("books")`, `@Tag("settings")`,
`@Tag("shell")` or `@Tag("demo")`). Never tag by release. Android device tests live in `src/androidDeviceTest` and run
as part of `heavyTest`.

CI doesn't run actionlint. For workflow changes, run `actionlint` locally. Version 1.7.12 doesn't recognize GitHub's
[`queue` key](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#concurrency) in
`canary.yml`. With that version, run `actionlint -ignore 'unexpected key "queue" for "concurrency" section'`
and `bash .github/test-canary.sh`.

Locally, run the narrowest tasks that cover your change: a fast test
(`./gradlew :sharedUI:jvmTest --tests '*QueuePageTest'`), a heavy test
(`./gradlew :sharedUI:heavyJvmTest --tests '*QueuePageBehaviourTest'`), or the touched module's compile
(`./gradlew :sharedLogic:compileKotlinJvm`).
Set `BUILD_SLOT_CPUS` to size `:sharedUI`'s parallel test forks (up to 3); it defaults to 2 when unset.

UI tests assert state, semantics and layout bounds. How a change looks and animates is checked in the running app,
with screenshots or a recording in the PR. Pixel-capturing tests are slow on CI and break with any design change.

## Releases

The version is `tessera` in `gradle/libs.versions.toml`, used by both apps. It follows epoch semantic versioning: the
first number is EPOCH × 100 + MAJOR, then MINOR and PATCH. The APK's `versionCode` is first × 10000 + MINOR × 100 +
PATCH, so MINOR and PATCH stay below 100.

1. Bump `CHROME_MAJOR_VERSION` in `sharedLogic/.../api/BrowserFingerprint.kt` to the current stable Chrome's major
   version ([Chromium Dash](https://chromiumdash.appspot.com/schedule)).
2. Run the dependency update check.
3. Set the `tessera` version.
4. From a full checkout with tags and `npx` installed, regenerate `CHANGELOG.md` with [git-cliff](https://git-cliff.org):
   `.github/changelog.sh --tag v<version> > CHANGELOG.md` (replace `<version>` with the new number). Omit `--tag v<version>`
   to preview Unreleased. Never edit the file by hand. The script keeps the original notes through `100.1.0` from
   that tag because those releases predate the public commit history. Commit the result with the version bump as
   `chore(release)`.
5. Merge that to `main` and wait for a green `Nightly` run on that commit (or run the `Nightly` workflow by hand on
   `main` for a same-day release). The release tag must go on the latest green `nightly` prerelease's commit; find it
   on the `nightly` prerelease page or with `gh api repos/dev-marzahn/tessera/git/ref/tags/nightly --jq .object.sha`, then tag it:

   ```sh
   nightly=$(gh api repos/dev-marzahn/tessera/git/ref/tags/nightly --jq .object.sha)
   git fetch origin main
   git tag -a v<version> "$nightly" -m "Tessera <version>" && git push origin v<version>
   ```

6. The tag starts `release.yml`. It checks that the tagged commit matches the latest green `nightly` prerelease, checks
   the tag against the catalog and the changelog, builds the DMG, and builds the signed APK once the `release`
   environment is approved. Check the release and its attestations:

   ```sh
   gh release download v<version> --repo dev-marzahn/tessera --pattern 'Tessera-*' --dir /tmp/tessera-<version>
   gh attestation verify /tmp/tessera-<version>/Tessera-<version>.apk --repo dev-marzahn/tessera
   gh attestation verify /tmp/tessera-<version>/Tessera-<version>.dmg --repo dev-marzahn/tessera
   ```

`./gradlew release` builds the same files locally (`releaseApk` and `releaseMac`), for testing before a tag and as the
fallback. It reads the signing settings from `~/.gradle/gradle.properties` (`tessera.signing.storeFile`,
`storePassword`, `keyAlias`, `keyPassword`; for notarizing, `tessera.mac.signingIdentity` and
`tessera.mac.notaryProfile`) and names any that are missing.

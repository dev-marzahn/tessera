# Contributing

For bug reports and feature requests, see the [README](README.md#report-a-bug).
Before merging, check that **Build and unit tests** and the conventions drift check pass.

The Gradle root project is `sankaku-app`.

## Prerequisites

- A JDK. The Gradle 9.9.4 wrapper downloads JDK 25 for the daemon if needed (`gradle/gradle-daemon-jvm.properties`).
  The JVM target is 17.
- Android SDK Platform 37, with the SDK path in `local.properties` (`sdk.dir=…`). The app compiles against and
  targets API 37.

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

`./gradlew :desktopApp:runDemo`, or a debug APK launched with `--ez demo true`, shows generated posts for test runs
and screenshots. The `:demo` module answers Sankaku requests inside the app. By default, it keeps sign-in,
favourites, votes and follows in memory only until you quit. Books and recommendations are empty, Save keeps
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

Discovery steps `d16` and `d17` keep a ledger between runs outside the repository, in `~/.sankaku-cli/feed-ledger.json` (or
`SANKAKU_FEED_LEDGER`): keyset cursors that later runs replay to see how long a cursor stays valid.

## Module boundaries

- `:sharedLogic` has no Compose dependency, so `:cli` runs the exact code the app uses.
- `:sharedUI` holds all UI. Only `ui/theme` and `ui/components` may opt in to `ExperimentalMaterial3ExpressiveApi`;
  screens use the components from there, so a pre-release signature change breaks few files.
- `:desktopApp` and `:androidApp` only start the app, Koin included: they call `startKoin` with `:sharedUI`'s
  `appModules`. Both apps enable the Koin compiler's `strictSafety` graph checks. `:sharedUI` leaves `strictSafety`
  off and never starts Koin outside its tests.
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

Pin the [dev-marzahn/conventions](https://github.com/dev-marzahn/conventions) catalog and plugins from JitPack
in [`settings.gradle.kts`](settings.gradle.kts). Keep both Gradle pins and all shared workflow and signing action
references in `.github/workflows/` on the same release. The Renovate preset in
`renovate.json` groups those updates and the Gradle wrapper bump in one PR. CI's `drift` job fails if the
oldest pin falls more than one release behind.

Keep Tessera-specific versions in `gradle/libs.versions.toml`. Run `./gradlew versionCatalogUpdate --interactive`,
review the proposed changes, then run `./gradlew versionCatalogApplyUpdates`. Use stable releases except for
`org.jetbrains.compose.material3:material3`, where we use the newest pre-release matching Compose Multiplatform's
major and minor version.

## Checks

`./gradlew check` runs the fast tests and detekt with type resolution. Its `NewApi` rule flags unguarded calls
that require a higher Android API level than Tessera's minimum (31). Kotlin warnings count as errors except in
`:sharedUI` tests. The fast tier excludes JUnit 5 tests tagged `e2e`, `ui` or `screenshot`.

`check` also runs `cpdCheck`, the [copy-paste check](https://github.com/dev-marzahn/conventions/blob/main/docs/quality.md#copy-paste-check).
It fails on repeated blocks of 17 or more Kotlin tokens in a module's main sources that aren't in its baseline.
Check the files and lines in the error. Remove new copies. If you renamed a file and the same copies have different
paths, run `./gradlew cpdBaseline` from the repository root. This replaces each module's `config/cpd/baseline.txt`
with all current matches. Review the diff before committing so you don't accept unrelated copies.

On a PR, `ci.yml` runs `./gradlew check assemble -x :androidApp:assembleRelease`. Neither `check` nor this PR
build runs Android Lint. To run it locally, use `./gradlew lint`. It checks the debug and release app variants
and the shared modules' Android targets. Look for existing findings in each Android module's `lint-baseline.xml`
and in per-task detekt files such as `sharedLogic/detekt-baseline-mainAndroid.xml`.

Only `nightly.yml` and `release.yml` call `android-lint.yml`. Lint must pass before either workflow builds the
APK or DMG.

- **Canary (`canary.yml`):** publishes on pushes to `main` without waiting for heavy tests.
- **Nightly:** runs `./gradlew heavyHostTest` for tagged JVM and Android host tests and `./gradlew heavyDeviceTest`
  on an emulator. If either test task or Lint fails, the workflow leaves the last nightly in place. Scheduled and
  manual runs skip heavy tests, Lint and packaging only if the `nightly` tag points to the run's commit and both
  the uploaded APK and DMG carry that commit's SHA in their labels.

A PR that changes a file listed under either workflow's `pull_request.paths` runs that workflow without publishing.
For example, changing `package-prerelease.yml` triggers both. Canary tests concurrency and packages the apps;
Nightly runs heavy tests and Lint before packaging.

The shared `publish-prerelease.yml` workflow moves the channel's tag (`canary` or `nightly`) to the build commit and
replaces that channel's GitHub prerelease. File names stay the same, for example `Tessera-canary.apk`. A title like
`Canary 100.4.0+10` means ten commits after `v100.4.0`. The app and Android's `versionName` show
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
(`./gradlew :sharedUI:heavyTest --tests '*QueuePageBehaviourTest'`), or the touched module's compile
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
   to preview Unreleased. Never edit the file by hand. The script reads the notes through `100.1.0` from the
   `v100.1.0` tag. Commit the result with the version bump as `chore(release)`.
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

### Signing

In CI, the `apk` job in `package-prerelease.yml` uses the `canary` environment for both canary and nightly builds.
The `apk` job in `release.yml` uses `release`. PR jobs use neither environment. In each environment, set four secrets
for the [shared Android signing action](https://github.com/dev-marzahn/conventions/blob/main/docs/workflows.md#signing):
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.

To build locally, run `./gradlew releaseApk` for the APK, `./gradlew releaseMac` for the DMG or `./gradlew release`
for both. Before building the APK, export `ANDROID_KEYSTORE_FILE` with the absolute path to the keystore instead of
`ANDROID_KEYSTORE_BASE64`. Export the two passwords and the alias under the same names as in CI.

To notarize the DMG, set both `tessera.mac.signingIdentity` and `tessera.mac.notaryProfile` in
`~/.gradle/gradle.properties`. Leave both unset to skip notarization.

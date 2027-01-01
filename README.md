# Tessera

Tessera is an unofficial [Sankaku](https://www.sankakucomplex.com) client for Android and macOS. Browse posts,
search by tag and keep posts and books in your [queue](GLOSSARY.md#the-queue). Sign in to favourite posts,
vote and follow tags.

> **Use at your own risk.** Sankaku has no affiliation with Tessera. Read Sankaku's
> [terms of service](https://legal.sankakucomplex.com/terms-of-service) before you connect. Tessera warns on first
> launch that Sankaku prohibits “unauthorized User software” and may restrict your account or IP address.
>
> **18+ only.** Sankaku is an adult site. You must confirm you're at least 18 to continue.

## Install

Choose a stable release on the [Releases page](../../releases). Use its version number in place of `<version>`.

### Android

Android 12 or newer.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/dev-marzahn/tessera"><img src=".github/obtainium-badge.png" alt="Get it on Obtainium" height="48"></a>

- **With [Obtainium](https://obtainium.imranr.dev)** (recommended): tap the badge above on your phone or add
  `https://github.com/dev-marzahn/tessera` in Obtainium to track updates.
- **By hand:** download `Tessera-<version>.apk` on your phone and open it. If prompted, allow your browser or
  file manager to install apps. Install each update the same way.

Google Play Protect may offer to scan the APK. You can also [check the download](#check-a-download) yourself.

### macOS

| Your Mac | Releases after 100.4.0 | 100.4.0 and older |
| --- | --- | --- |
| Apple silicon | `Tessera-<version>-macos-arm64.dmg` | `Tessera-<version>.dmg` |
| Intel | `Tessera-<version>-macos-x64.dmg`. CI starts releases after 100.5.0 on an Intel Mac and checks their first screen. For releases after 100.5.2, it also loads every class of the app there. It checks no other screen on an Intel Mac. | — |

1. Download the DMG for your Mac, open it and drag Tessera to Applications.
2. Open Tessera. Apple hasn't notarized the DMG. If macOS blocks the app, dismiss the warning.
3. In System Settings → **Privacy & Security**, find the message about Tessera under **Security**.
   If you trust the download, click **Open Anyway** and confirm when prompted.

To update, open **Update available** in Settings → Updates, download the DMG and replace Tessera in Applications.
Repeat steps 2 and 3 if macOS asks.

### Go back from a canary or nightly

[Canaries and nightlies](CONTRIBUTING.md#canary-and-nightly) are prereleases for testing. Settings → About shows the
stable release a build is based on, before the `+`: `100.4.0+10.41cebfe` is based on 100.4.0. To go back to that
release:

- **Android, releases after 100.4.0:** install the release's APK over the build. Your data stays.
- **Android, 100.4.0:** try the same. Android refuses the APK over a build with version code 100050000, since 100.4.0
  has the lower code 1000400. In that case uninstall Tessera first, which [deletes the app's data](#privacy) but not the
  posts you saved.
- **macOS:** replace Tessera in Applications with the one from its DMG. Your data stays.

## Check a download

To check that a stable build came from this repository, install the [GitHub CLI](https://cli.github.com) and run
`gh auth login` once. Then open a terminal in the download folder and run the command for your file, with the version
number filled in.

For releases after 100.4.0:

```sh
gh attestation verify 'Tessera-<version>.apk' --repo dev-marzahn/tessera --signer-repo dev-marzahn/conventions
gh attestation verify 'Tessera-<version>-macos-arm64.dmg' --repo dev-marzahn/tessera --signer-repo dev-marzahn/conventions
gh attestation verify 'Tessera-<version>-macos-x64.dmg' --repo dev-marzahn/tessera --signer-repo dev-marzahn/conventions
```

For 100.4.0 and older:

```sh
gh attestation verify 'Tessera-<version>.apk' --repo dev-marzahn/tessera
gh attestation verify 'Tessera-<version>.dmg' --repo dev-marzahn/tessera
```

For 100.1.0 and older, write `--repo dev-marzahn/tessera-app`, the repository's name when they were built.

## Privacy

Tessera contacts only two services:

- **Sankaku:** its API, sign-in and image servers, for everything you browse. Signing in is optional.
- **GitHub:** at launch or when you turn on Settings → Updates → **Check for updates**, Tessera checks GitHub's API
  for the latest release without an account or token. A completed check prevents another for 24 hours. A failed
  request doesn't start that wait. Turn the setting off to stop these checks.

Tessera has no analytics, telemetry or ads. It sends your password only to Sankaku at sign-in and doesn't save it.
In Settings → Diagnostics you can see request methods, hosts, redacted paths, statuses and timings. Tessera keeps
this log in memory. You choose whether to [share it or a crash report](#report-a-bug).

Tessera stores this data on your device:

| What | macOS | Android |
| --- | --- | --- |
| Sign-in tokens, with your account's id, name and avatar address | The login keychain, as `dev.marzahn.tessera`. If Tessera can't open the keychain, it keeps tokens in memory until you quit. | App storage (`files/datastore/tokens.preferences_pb`), encrypted with AES-256-GCM; that key (`shared_prefs/tessera_token_keyset.xml`) is itself encrypted with a key in the Android Keystore |
| Queue and recently closed tabs, including searches, places, kept items, preview MD5s and ratings (`tabs.json`, backup `tabs.v1.bak` and unreadable data in `tabs.json.broken`). On Android also your way through the queue: the items you went through, what you opened or kept from each, and the kept posts you are going through, with the IDs of those you dropped. | App data | App storage |
| Tags, rating and type (video, GIF, picture or Flash) of each post in your queue that has loaded, with its ID (`kept-posts.json`). An entry is deleted when its post leaves the queue. | App data | App storage |
| Tags learnt from Sankaku, for search chips and autocomplete (`tags.json`) | App data | App storage |
| Seen history (`seen.json`): up to 50,000 post and book IDs combined, with timestamps and available post MD5s. Cleanup removes entries older than 90 days. The file also holds up to 5,000 preview hashes with post IDs and available parent IDs and upload times. | App data | App storage |
| Favourites, votes and follows you made while Sankaku couldn't be reached, with your account's id, until they're sent (`outbox.json`). If that file is damaged, Tessera keeps its contents in `outbox.json.broken`. Both files are deleted when you sign out, when another account signs in and when Tessera starts with nobody signed in. | App data | App storage |
| [Feed marks](GLOSSARY.md#browsing) (`feed-marks.json`): post IDs and upload times for Following and For you, plus unread gaps for Following only. Signing out clears these marks. | App data | App storage |
| Book places (`readings.json`): where you left each book while signed out. While signed in, Tessera records finished books and unsent places. Only unsent places include your account ID. Signing out clears both the finished markers and unsent places. If the file is damaged, Tessera keeps its contents, including places from while you were signed out, in `readings.json.broken` until you sign out or use **Clear everything**. | App data | App storage |
| That you accepted the first-launch screen (`first-launch.json`) | App data | App storage |
| Settings: G only and Always start in G only (`privacy.json`), the update check and the newest release it found (`updates.json`), the queue (`queue.json`), video volume and mute settings (`player.json`), post size (`grid.json`), tips already shown (`tips.json`) | App data | App storage |
| Android-only settings: Hide in Recents and Start on (`privacy.json`), queue buttons and Left-handed (`accessibility.json`) | — | App storage |
| Crash report: time, app version, exception classes and stack frames, without exception messages (`crash.txt`) | App data | App storage |
| Today's queue activity: sources you added or closed, IDs of posts you liked and IDs of posts or books you dropped (`today.json`). Signing out clears the likes. | App data | App storage |
| Copy of the queue and all of `seen.json` for sharing when you export the queue | — | App cache (`cache/exports/tessera-queue.json`) |
| Cache limits you choose in Settings → Storage (`cache.json`) | App data | App storage |
| Image cache: previews, samples and full images, 2 GB by default | `~/Library/Caches/Tessera/images/` | App cache (`cache/images/`) |
| Video cache, 1 GB by default | — (videos stream without one) | App cache (`cache/video/`), with its index in `databases/exoplayer_internal.db` |
| Posts you save | `~/Downloads/Tessera/` | `Download/Tessera/`, visible to other apps |

- **App data** on macOS is `~/Library/Application Support/Tessera/`, which also holds `instance.lock`, so that only
  one Tessera runs at a time.
- **App storage** on Android is the app's private storage. Tessera opts out of Android's cloud backup, so none of it
  goes to Google. A device-to-device transfer to a new phone can still copy it; the tokens can't be decrypted there,
  so you sign in again. Uninstalling Tessera deletes it all, except the posts you saved.
- **Damaged files:** when Tessera finds one of its saved JSON files damaged, it uses that file's defaults and writes an
  entry to the platform's log: logcat on Android, standard error on macOS. The entry has the file's name, the exception
  classes and the stack frames. It leaves out the exception messages, which can quote IDs from the file.

### Clear local data

- **Settings → Account → Sign out** deletes your tokens, seen history and the cached Android queue export, along
  with the account data marked above, `outbox.json.broken` and `readings.json.broken`.
- **Settings → Storage → Clear cache** empties the image cache and, on Android, the video cache.
  **Clear saved tabs** (**Clear the queue** on a phone) removes open and recently closed tabs, `kept-posts.json`,
  `tabs.v1.bak`, `tabs.json.broken` and the cached Android queue export.
- **Settings → Privacy → Clear everything** clears those caches and tabs, seen history, the cached queue export,
  recent searches, learned tags, feed marks, today's queue activity and book places, including
  `readings.json.broken`. You stay signed in. Your settings, pending changes in `outbox.json` and
  `outbox.json.broken`, and downloaded posts remain.

## Report a bug

Open an [issue](../../issues/new/choose) with the bug or feature form. In Settings → Diagnostics, **Report a bug**
opens the bug form with your version, OS and device filled in. Use **Copy log** if you want to paste in the log.

After a crash, look for “Tessera closed unexpectedly” at the next launch. **Report** copies the report for you to
paste, deletes the file and tries to open the bug form. **Dismiss** deletes it without opening the form.
On macOS, Tessera doesn't save errors that leave the app running.

## Build from source

See [Prerequisites](CONTRIBUTING.md#prerequisites), [Running](CONTRIBUTING.md#running) and
[Checks](CONTRIBUTING.md#checks).

## Licence

Copyright the Tessera authors. Tessera is free software under the GNU General Public License, version 3 only
(GPL-3.0-only); see [`LICENSE`](LICENSE). Settings → About lists the open-source libraries it uses and their licences.

The "Get it on Obtainium" badge is from [Obtainium](https://github.com/ImranR98/Obtainium) (GPL-3.0).

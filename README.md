# Emakimono

An unofficial Android client for browsing Pixiv.

Emakimono is not affiliated with, endorsed by or connected to Pixiv Inc. It is developed entirely by AI.

## Warning

Emakimono talks to Pixiv's private app API, which is not meant for third-party clients and is used against Pixiv's terms of service. It may break whenever Pixiv changes that API, and using it may put your Pixiv account at risk. Use it at your own risk.

## Features

- Log in with a Pixiv account, and log out again.
- Move between Home, Search, Likes, Downloads and You with a bottom bar; each keeps its place while you visit the others.
- Home has four tabs: For you with today's rankings, works from artists you follow, daily, weekly and monthly rankings, and recommended artists.
- Search works and artists with tag suggestions as you type, trending tags and recent searches; sort works by newest or oldest (popular with Pixiv Premium) and match tags partially, exactly or in titles and descriptions.
- Open an artist's profile with their illustrations, manga, series and likes, and follow them publicly or privately.
- Open a series with its parts numbered and watch it.
- See your own public and private likes, and the artists you follow, publicly or privately.
- Every list loads more as you scroll and refreshes when pulled down; For you also loads again by itself when the connection comes back.
- Open a work in a viewer and swipe sideways through the feed; scroll its images, zoom in, read its tags and description, browse more works from the artist and related works, go on to a tag's works, the artist or the series, share a work or open it in the browser.
- Like works, follow artists and watch series from any screen that shows them, privately too from the viewer; a like, follow or watch shows at once on every screen and is undone if Pixiv refuses it.
- Pixiv links to a work or an artist open in the app, on top of whatever you were looking at; Back returns to it.
- When Pixiv limits requests, a banner counts down until the app tries again; lists and images that were loading continue by themselves.
- Download one image or all images of a work in their original quality, from the viewer or by holding a work's tile in any list. Downloads wait in a queue that keeps going in the background and continues by itself when the connection comes back; if Android stopped the app in the background, it continues the next time you open the app. Images are saved to `Pictures/Emakimono/` (or into `Pictures/Emakimono/<artist>/`, depending on the file naming setting) and animations to the same folders under `Movies/Emakimono/`; both show up in your gallery app.
- Animated works (ugoira) play in place in the viewer, with a thin bar below showing where the loop is. They download as MP4 videos, made from the largest ZIP Pixiv offers (up to 1920×1080), and can be shared as a video. With the animation format set to "MP4, original size", larger animations are instead saved at their original size, built from frames fetched one by one.
- The Downloads tab shows what each download is doing. A download that fails says why in plain words and can be retried, which fetches only the missing images; downloads can be paused, resumed and cancelled. Tapping Download on a work that is already saved or queued fetches nothing twice.
- Settings (You tab → Settings): which Home tab the app opens on, file naming (six choices, all keeping the work's ID and page number; the default, `123_p0_Title`, puts the ID first, so the pages of one work sort next to each other, and three choices put each artist in their own folder; page numbers are zero-padded so they sort in page order), how many downloads run at once (1 to 4), the animation format (MP4, or MP4 at original size for animations larger than 1920×1080), the image cache size (250 MB to 2 GB, applied the next time the app starts) and clearing the cache, whether to preload images, the next works in the viewer and the next rows in lists (always, on Wi-Fi only, or never), opening Pixiv links, and a log of the times Pixiv limited the app.
- The app asks `git.teamflux.de` for its newest release at most once a day (or week) when you open it, and marks the You tab with a dot when a newer version is out; a banner on the You tab opens the release page, and "Check now" at the bottom of the tab checks at once and shows when it last checked; set "Check for updates" in Settings to Never to turn the automatic check off.

## Opening Pixiv links

Android only opens links in an app that has proven it owns the website, which Emakimono cannot do for pixiv.net. So you allow it once yourself: on the You tab, open Settings and tap "Open Pixiv links". Android's "Open by default" page for the app opens; tap "Add link", tick both `www.pixiv.net` and `pixiv.net`, and confirm. On Android 10 and 11 the app's App info page opens instead; choose "Open by default" (under "Advanced") and set "Open supported links" to "Open in this app". From then on, links to `pixiv.net/artworks/…` and `pixiv.net/users/…` (also under `/en/`) open in the app. Other Pixiv pages, such as novels, still open in the browser.

## Following privately

Tapping Follow follows an artist publicly. To follow privately, hold the Follow button in the viewer or on the artist's profile and choose "Follow privately"; the same menu moves an artist between public and private, or unfollows. An artist the app knows you follow privately — because you followed them privately in the app or it has seen them in your private list (You → Following → Private), and not in your public list since — stays private when you unfollow and follow again with a tap. Its Follow button reads "Following privately", and a tap that follows privately again says "Followed privately, as before". For anyone else a tap follows publicly; hold the button to choose. The Follow buttons in artist lists are tap-only.

Likes work the same way: hold the heart in the viewer and choose "Like privately". A work you liked privately shows a lock next to the heart in the viewer, and liking it again with a tap stays private and says "Liked privately, as before". The app remembers private likes and follows across restarts and forgets them when you log out.

## Not yet

- Tested only on emulators with Android 10 and 17: not on Android 11 to 16, and not on a real phone, so MP4 conversion has not run on a hardware video encoder.
- No Pixiv Fanbox, no multiple accounts, no novels and no comments.

## Permissions

- **Notifications** (optional, asked on your first download): show the progress of your downloads and when they are done. Downloads work the same without them.
- **Running in the background**: lets the download queue keep going while the app is closed. It is granted when the app is installed and only used while downloads are running.

The app needs no storage permission; it saves files through Android's shared Pictures and Movies folders.

## Building

Requirements: JDK 25 and an Android SDK with platform `android-37.2` and build-tools `37.0.0`, found through `ANDROID_HOME` or `sdk.dir` in `local.properties`.

```sh
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

To build a signed release, set `emakimonoStoreFile` (absolute path to the keystore), `emakimonoStorePassword`, `emakimonoKeyAlias` and `emakimonoKeyPassword` in `${GRADLE_USER_HOME:-~/.gradle}/gradle.properties`, or as `ORG_GRADLE_PROJECT_<name>` environment variables in CI.
Then `./gradlew :app:assembleRelease` writes `app/build/outputs/apk/release/app-release.apk`.
Without these properties the same command builds `app-release-unsigned.apk`.

To create a keystore with a key for Emakimono (`keytool` asks for the password):

```sh
keytool -genkeypair -keystore /path/to/emakimono.p12 -storetype PKCS12 -alias emakimono -keyalg RSA -keysize 4096 -validity 10000
```

The project also opens in Android Studio.

Debug builds are signed with `app/debug.keystore` when that file exists (it is not in the repository), so they keep one signature across machines.
They also contain four receivers for checks over `adb shell am broadcast`: `SeedSessionReceiver` (log in with a refresh token), `EnqueueReceiver` (queue a download), `RateLimitReceiver` (close a rate gate) and `EncodeTestReceiver` (encode a test MP4); the comment above each class shows its command.

## Releases

Forgejo Actions (`.forgejo/workflows/`) runs the tests, lint and a debug build on every push to `main` and on pull requests.
A tag `v<versionName>` builds the signed APK and attaches it to a release on the forge; the message of an annotated tag becomes the release notes.
It needs the secrets `EMAKIMONO_KEYSTORE` (the keystore, base64) and `EMAKIMONO_KEYSTORE_PASSWORD`.
With the variable `MIRROR_GITHUB_REPO` (`owner/name`) and the secret `MIRROR_GITHUB_TOKEN` set, `main` is pushed to GitHub after each passed check and the same release is created there.

To release: raise `versionName` and `versionCode` in `app/build.gradle.kts`, commit, `git tag v<versionName>`, push the branch and the tag. A tag message that is only the tag name counts as no message. A version with a hyphen, such as `1.0.0-rc.1`, becomes a pre-release; the app offers pre-releases only to someone who runs one.

## Licences

Emakimono is licensed under the GNU General Public License v3.0 or later (GPL-3.0-or-later), see `LICENSE`.

The bundled typeface Zen Kaku Gothic New is licensed under the SIL Open Font License 1.1, see `LICENSE-FONT.txt`.

# LinkGrab

An Android app that downloads TikTok, Instagram and Facebook videos when you copy their link.

[![Download APK](https://img.shields.io/badge/Download-APK-0B6E4F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/withmehedi007/LinkGrab/releases/latest/download/LinkGrab.apk)

For 64-bit Android phones with Android 7 or newer. While this repository is private, the button works only when you are signed in to GitHub with access to it.

## How it works

1. Pull down the quick panel and tap **Download mode**. A small round icon appears on the screen.
2. In TikTok, Instagram or Facebook, tap **Share > Copy link**.
3. The video downloads by itself, in the best quality the site offers, to `Movies/LinkGrab`.
4. Tap **Download mode** again to turn it off. While it is off, the app does nothing.

| Icon | Meaning |
|---|---|
| Grey arrow | Waiting for a link |
| Blue ring or number | Downloading, with the percentage |
| Small orange number | Links waiting in the queue |
| Green tick | Saved |
| Red mark | Failed. Tap to try again |

Copying the same video twice downloads it once. Tap the icon to download it again anyway.

## First use

1. Install the APK and open LinkGrab.
2. Allow the popup and notifications, and remove the battery limit.
3. Add the **Download mode** button to the quick panel. On Samsung phones, add it by hand with the pencil in the panel.

## Lists and accounts

- **Downloaded** and **Failed** keep the links apart. Failed links show the reason and a Retry button.
- **Accounts** is optional. The app always tries without a login first, and uses an account only when that fails. You log in on the site's own page. The password is not saved. The login cookies stay in the app's private storage on the phone. Use a spare account, because sites can block accounts used for downloading.

## Why the icon must stay on the screen

Since Android 10, only the app in focus may read the clipboard. After you touch the screen, the icon takes focus for a few hundredths of a second, checks whether a new link was copied, and gives focus back. The app does not need accessibility access.

## Build

Needs Android Studio with Android SDK 37.

```
./gradlew assembleRelease
```

On Windows, `build.sh` does the same with Android Studio's own Java. The APK is written to `app/build/outputs/apk/release/`.

## Built with

- [yt-dlp](https://github.com/yt-dlp/yt-dlp), which the app keeps up to date by itself
- [youtubedl-android](https://github.com/yausername/youtubedl-android), which runs yt-dlp, Python and FFmpeg on Android

## License

[GPL-3.0](LICENSE), the same as youtubedl-android. Download only videos you are allowed to save.

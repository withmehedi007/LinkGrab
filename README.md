# LinkGrab

An Android app that downloads TikTok, Instagram and Facebook videos when you copy their link.

[![Download APK](https://img.shields.io/badge/Download-APK-0B6E4F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/withmehedi007/LinkGrab/releases/latest/download/LinkGrab.apk)

For 64-bit Android phones with Android 7 or newer.

## How it works

1. Pull down the quick panel and tap **Download mode**. A small round icon appears on the screen.
2. In TikTok, Instagram or Facebook, tap **Share > Copy link**.
3. The video downloads by itself, in the best quality the site offers, to `Movies/LinkGrab`.
4. Tap **Download mode** again to turn it off. While it is off, the app does nothing.

| Icon | Meaning |
|---|---|
| See-through arrow | Waiting for a link. A slider in the app sets how visible it is |
| Blue ring or number | Downloading, with the percentage |
| Small orange number | Links waiting in the queue |
| Green tick | Saved |
| Red mark | Failed. Tap to try again |

Short messages such as "Link copied" and "Downloaded" jump out next to the icon. If the app misses a link, tap the icon.

The small LinkGrab icon in the status bar changes in the same way. Finished videos wait silently in the notification panel, nothing drops down over the video you are watching.

Posts without a video, such as photos and text, are skipped.

## One copy of each video, the best one

When you copy a video that you already have, the app first compares the quality:

- The same or lower quality: nothing is downloaded.
- Higher quality: the better copy is downloaded, and then the old one is deleted.
- You deleted the video from the phone: it is downloaded again.

The app only ever deletes videos that it saved itself.

## First use

1. Install the APK and open LinkGrab.
2. Allow the popup and notifications, and remove the battery limit.
3. Add the **Download mode** button to the quick panel. On Samsung phones, add it by hand with the pencil in the panel.

## Updates

**Check for update** at the bottom of the app gets the newest release from this page, checks its checksum and installs it. The first time, Android asks you to allow LinkGrab to install apps. On Samsung phones, Auto Blocker may have to be off while updating.

## Lists and accounts

- **Downloaded** shows every saved video with its picture. Tap one to play it.
- **Failed** shows the reason, with buttons to copy the link or try again. **Copy all links** copies the whole list.
- **Accounts** is optional. The app always tries without a login first, and uses an account only when that fails. You log in on the site's own page. The password is not saved. The login cookies stay in the app's private storage on the phone. Use a spare account, because sites can block accounts used for downloading.
- The Accounts page shows which account is connected. The reload button asks the site whether it still is. Tap an account to open the site with it. Videos that needed the account are marked "with account".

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

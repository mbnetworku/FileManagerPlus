# File Manager Plus: notes for coding assistants

This is the Kotlin Android project for File Manager Plus (called MB File Manager TV and MB Files before 4.1.0; the owner chose the new name and the glass folder icon). It runs on Android TV with a D-pad and on phones and tablets with touch. The application ID stays `com.mbclone.tvfilemanager`, because a new one would be a separate app instead of an update; source is in `app/src/main/java/com/mbclone/tvfm`.

## Build

- Use JDK 17, the Android SDK (its location goes in the local `local.properties` file), Gradle 8.7, and `assembleRelease`.
- The release signing settings are local in `keystore.properties`. Never commit that file, a keystore, or `local.properties`.
- Bump `versionCode` and `versionName` for each TV update. Verify the output version in `app/build/outputs/apk/release/output-metadata.json`.
- `build.cmd` sets the JDK and a separate Gradle cache folder, because a user profile's `.gradle/native` folder can deny access to a lock file. Edit its paths for your own machine.

## UI and navigation

- The look is one standard: white frosted "Liquid Glass" on a soft silver backdrop with one blue highlight. The owner asked for no purple anywhere. `Appearance.kt` always starts with it; Dark is only used when it is chosen in Settings, and the app no longer follows the device's dark setting.
- `Glass.kt` holds the look. The backdrop is painted once at 320x180 and stretched, and the panels are see-through sheets over it, because blurring live content under every panel is too slow for TV boxes. Real blur (`RenderEffect`, Android 12+) is only used behind dialogs. Colours are in `values/colors.xml`, with a dark set in `values-night` and thinner dialog glass in `values-v31`. There is no `drawable-night`; shapes take their colours from those files.
- `MainActivity.kt` builds two layouts. TV: side panel, title with a floating toolbar, file list, and a details panel with a preview and action buttons. Touch (`Ui.compact`): title bar, scrolling tools, three dots on every row, a menu with a `FactCard` (preview and facts) and an action bar.
- `Device.kt` decides which layout is used, never the screen width. It looks at the TV mode, TV features, touchscreen, battery and telephone; **Settings → Device type** (`device` in the `main` preferences) overrides it. `Device.follow` rebuilds open screens when the choice changes. Use `byInput("remote text", "touch text")` for instructions and `Device.word()` for "TV", "phone" or "tablet".
- Everything must work with a remote **and** with a finger. `Touch.kt` has `ZoomPan` (pinch, double tap, drag, swipe; the photo viewer uses it for the remote too), the button bar and `FactCard`. Custom views need both `onKeyDown` and `onTouchEvent`. A clickable view also becomes focusable, so set `isFocusable = false` on things the remote should skip.
- RIGHT on a file enters the details panel, LEFT goes back; LEFT on a file goes to the side panel. In the grid only the first column goes to the side panel and only the last one to the details panel. MENU or holding OK opens the full menu.
- `Ui.kt` contains `Ui.screen()` (the page skeleton of all other screens), `RowList` (a remote-friendly list), `DetailsPane`, `Ui.menu()`, and `showTv()` for androidx dialogs. Use `tint()` and `tints()` for colours; `Context.getColor` crashes on Android 5.
- Lists use stable ids, and the side panel is refreshed with `SideAdapter.refresh()`. A plain `notifyDataSetChanged()` without stable ids makes the remote's cursor jump to another panel.
- Dialogs that cannot be undone pass `careful = true`, which puts the cursor on the safe button.
- Ask for text with `askText()`. It opens the TV keyboard and marks the old text again, because TV keyboards move the cursor to the end while they open and would otherwise add to the old name.
- Give every `HorizontalScrollView` `isFocusable = false`. When it takes the focus, Android uses up the next key, even BACK, to move away from it.
- UP from the first file goes to the toolbar and DOWN from the toolbar goes back to the file. Lists stop at their last row.
- `FileAdapter.kt` draws files and type icons, `Tree.kt` the side panel, `FileFacts.kt` the previews and facts in the details panel. Keep thumbnails and editor content in their real colours.

## Apps: extract, disable, enable

- `AppTools.kt` holds the jobs and `Apps.kt` the screen. A normal app is saved as one `.apk`; a split app as one `.apks` ZIP with all of its parts. Files go to `Download/Extracted Apps`, or `Extracted Apps` on a USB drive, and are checked before they are reported as saved.
- `ApkmInstaller.kt` installs `.apkm`, `.apks` and `.xapk` in one Android session and leaves out parts for other processors.
- A normal app may not disable other apps. `Adb.kt` is a small client for the device's own debugging service at 127.0.0.1:5555. It needs debugging to be on and the user's one-time "Allow USB debugging?" approval, and then runs `pm disable-user` or `pm enable`. Never approve that question on the user's behalf. `AppTools.whyProtected` keeps the home screen, keyboard, Settings and core system apps from being disabled.

- `MoreApps.kt` is the list of the owner's other apps at the end of Settings (download, open, update, uninstall). It checks the package name and the certificate before Android's installer opens. Release file names and keys of those apps are written there.

## File safety and tests

- `Ops.kt` performs copy and move; `Fs.kt` handles storage access. Replacements stage a new file before renaming it over the destination. Test Replace, cancel, Keep both, Skip, USB/SAF writes, and folder merges with disposable files and hash checks.
- On some Android TV devices, apps installed over ADB may be removed. Copy the APK to `/sdcard/Download`, open it inside the app, and use the Android package installer. Verify the package version with `dumpsys package` afterward.
- Do not treat a successful build as proof that every feature works. `AI_MEMORY.md` records confirmed TV results and remaining checks. Add dated evidence when testing a feature.
- Test builds contain a self-test that needs no screen: `adb shell am instrument -w com.mbclone.tvfilemanager.debug/com.mbclone.tvfm.SelfTest` (source in `app/src/debug`). It checks copy, replace, cancel, move, trash, ZIP, safe saving, text encodings, previews, Word, Excel, CSV and PDF reading, the device-control key and app extraction, and writes `MBFM_Test/selftest.txt`. The media and document checks need sample files in `MBFM_Test/media` and `MBFM_Test/docs`; the document checks are skipped without them.
- `PhoneTest` (also in `app/src/debug`) uses the touch layout on a phone-sized display that exists only in memory: `adb shell am instrument -w --no-hidden-api-checks -e part files com.mbclone.tvfilemanager.debug/com.mbclone.tvfm.PhoneTest`, with the parts `files`, `screens`, `viewers`, `photo` and `video`. It taps, swipes, drags and pinches, checks the results, and saves pictures in `MBFM_Test/phone-shots`. Nothing appears on the TV, but run it while nobody is watching.
- `Ui.screen` puts its list inside a glass panel in `scr.body`. A screen that shows something else must replace the content there (see `OfficeActivity.fill`), never add a second block to `scr.root`.
- `Fs.replace` saves text and photos through a temporary file, so a failed save keeps the original.
- Only use disposable test files for destructive actions; keep personal files untouched. Do not alter system security settings to make installation work.

## Repository

The project repository is `https://github.com/mbnetworku/FileManagerPlus` (the old name `MBFileManagerTV` still redirects). Push source changes only when the user explicitly asks in the active request. Keep signing material, APK outputs, local machine settings and build caches out of commits.

## Downloads and security documentation

- The README download button expects `MBFileManagerTV.apk` and `SHA256SUMS.txt` on the latest GitHub Release. Keep those names stable; follow `docs/RELEASING.md` when publishing an authorized update.
- `SECURITY.md` describes permissions, private reporting, and existing network/credential limitations. Do not claim these limitations are fixed without code changes and validation.
- Keep README test status tied to the version actually tested. A signature check or build pass does not establish TV functionality.

# File Manager Plus project memory

The app was called MB File Manager TV and MB Files until 4.1.0; older notes below use those names.

Updated December 15, 2026. The workspace is the project folder. The Kotlin namespace is com.mbclone.tvfm and the installed package is com.mbclone.tvfilemanager. The application serves TV remotes and phone touch input.

## Build and device

Run build.cmd assembleRelease from the project root. Check build.log for exit=0 and confirm the APK version in app/build/outputs/apk/release/output-metadata.json. Versioned artifacts live in the sibling builds folder. Signing credentials are local and excluded from git.

On December 15 the TV reported version 3.1.2 (code 28) after an on-device update. Its network address changed during testing, so use adb mdns services to rediscover it. The normal update route on this TV is to open the APK in Downloads and use Android's package installer. The 3.1.2 update completed and the app opened; an earlier 3.1.0 installer attempt briefly resurfaced showing Installing.

Version 3.1.0 release built successfully. The signed APK is in the sibling builds folder. A TV screenshot is kept outside the repository. It shows the translucent side panel, toolbar, chips and file cards at 1920x1080. This verifies rendering only; no phone screenshot exists yet.

## Copy engine

Ops.kt handles transfers. Fs.kt handles filesystem operations and the Storage Access Framework fallback. MainActivity.kt owns clipboard, selection, destination and conflict dialogs.

Version 3.0.0 could delete an existing destination before replacement succeeded. Folder merges could also truncate existing files in place. Version 3.0.1 stages replacements in a temporary sibling, checks the staged length, then renames it over the old file. File/folder collisions report an error. Replacement needs space for the temporary file. A provider that blocks direct staging or rename may reject Replace. A multi-file merge commits one file at a time.

## Evidence and outstanding checks

Earlier 2.x TV runs verified normal USB copy with matching checksums for a small text file and a 60 MB file, Keep both, selection and Trash. Those runs did not exercise interrupted Replace.

Regression checks for 3.0.1: use disposable source and destination folders containing the same filename with different contents. Verify successful Replace by checksum. Cancel a larger replacement and verify the old destination and source survive. Repeat inside a merged folder and on USB. Confirm storage-provider failures preserve the destination. A process kill may leave a hidden .mbfm-*.part sibling.

The 3.x browser redesign lives in MainActivity.kt, FileAdapter.kt, Tree.kt and the shared drawable resources. Phone rendering and the full set of editors and network providers still need device coverage.

## Function test status (December 15, 2026)

Version 3.1.2 (code 28) is installed on the TV. Signed release build succeeded using the workspace Gradle cache and in-process Kotlin compiler. The long file-action menu uses two columns and shorter labels on TV; screenshot kept outside the repository. UI bounds showed ten actions in five rows, from y=405 to y=781 on a 1920x1080 screen. D-pad DOWN moved focus to Properties and LEFT moved it to Create ZIP; the dialog was then closed without acting on a file. This confirms layout and navigation, not the underlying file actions. `GPT.md` contains repository-facing build and test notes.

Confirmed in earlier 2.x TV runs: ordinary USB copy with matching checksums (small text and 60 MB file), Keep both, multi-selection, Move to Trash, library counts/views. These do not prove the 3.x replacement fix or all features.

Confirmed for 3.1.0: signed release build completed; TV package version reported 3.1.0; MainActivity rendered at TV resolution with folder tree, breadcrumb, toolbar, filter chips and file cards. A disposable folder /sdcard/Download/MBGlassQA1215 contains notes.txt, table.csv, sample.zip, sample.png, sample.pdf and silent.wav. It is test data, not user data. The TV package installer resurfaced with an Installing modal when test interaction resumed; do not claim a functional test passed while that modal is present.

Still needs hands-on checks on 3.1.0: copy, move, replace, cancel, Keep both, Skip, rename, delete and Trash restore/empty; search, sort, grid/list, favorites, properties, shares, app list, duplicate finder; PDF, image, audio/video and Office viewers; photo/video/text editors; archive browse/extract/create where supported; SMB, FTP, FTPS, SFTP, WebDAV and phone bridge with configured servers; SAF/USB paths; phone touch layout and TV remote focus. Record each result and fix reproducible failures. Keep replacement test data separate from personal files and verify hashes before cleanup.

## Update (December 16, 2026)

Version 3.3.8 (versionCode 40) built successfully as a signed release. The file type text on file icons is smaller (7sp for larger icon tiles, 5sp for compact tiles), with font padding removed. The white TV layout, compact navigation and menu styling from the 3.3.x redesign are included. APK: `app/build/outputs/apk/release/app-release.apk`; it was copied to `/sdcard/Download/MBFileManagerTV-3.3.8.apk`.

Installed the APK on the TV through MB Files and the system installer. `dumpsys package` reported versionName 3.3.8 / versionCode 40. The app launched back into its Download folder at 1920x1080. Screenshot: `app/build/qa-tv-338-live.png`. This verifies the release build, TV installation, launch, and main-screen rendering; it does not verify all file operations or viewers. The project repository is public; it is now `https://github.com/mbnetworku/FileManagerPlus` (earlier name `MBFileManagerTV`).

Disposable TV checks: PDF and TXT type tags rendered at the reduced size. Copied `copy-check.txt` from a temporary Source folder into Destination; source and destination MD5 were both `7223b19dfb84b42a0cff7ecb68403cb1`. Pressing the remote Back key in Source returned to its immediate parent. The uniquely named QA folder was removed afterward. No personal files were used.

## Update (December 17, 2026)

Version 3.3.9 (versionCode 41) built successfully as a signed release. `ApkmInstaller.kt` streams the base APK and split APKs from a ZIP-based APKM into one Android `PackageInstaller` session, then forwards Android's install confirmation. The browser has an Install APKM action and recognizes APKM as an app package. `Appearance.kt` follows the device's light/dark setting by default; a Theme toolbar button and More > Appearance offer Light and Dark overrides. Dark colors, dialogs, file cards and focus states use night resources. Theme recreation saves the current folder, cursor, search/library view, selection and clipboard.

The signed APK is in `/sdcard/Download/MBFileManagerTV-3.3.9.apk` on the TV. A read-only inspection of an existing APKM on the TV found `base.apk`, many `split_config.*.apk` entries and `info.json`, matching the supported ZIP-based structure. The TV was showing the AirPlay receiver, so no install or theme interaction was performed on the TV during this update. Its installed file manager version remained 3.3.8 at that point. Build output: `app/build/outputs/apk/release/app-release.apk` (SHA-256 `F9548BCC744752B107F21447AE1751D7475E7EA46D6709F55AE1318B5DCE6DC1`).

## README, security policy, and download release (December 17, 2026)

The repository was confirmed public through GitHub; older entries describing it as private are historical. Redesigned README.md with a direct APK button, installation steps, TV controls, appearance/APKM guidance, feature limits, permissions, and version-specific test status. SECURITY.md documents private reporting and existing network/credential limitations; these documentation changes do not fix app code. GPT.md and docs/RELEASING.md explain how to keep release asset names and validation accurate.

Published release v3.3.9 from source commit `2477dbd03d50267822203851658ca593cd48f0cc`, with `MBFileManagerTV.apk` (7,406,173 bytes) and `SHA256SUMS.txt`. The APK's v1/v2 signatures, package ID, version 3.3.9/code 41, and ARM64/ARMv7 libraries were verified. An anonymous download through the README's latest-release URL matched the signed local APK and published SHA-256. No APK rebuild or additional device test was performed for this documentation update.

GitHub private vulnerability reporting was enabled and read back as enabled. SECURITY.md notes current SFTP host-key verification, FTPS identity-checking, cleartext transport, and reversible credential-storage fallback limitations. These remain pending implementation review; do not describe the app as security-audited or all functions as tested.

## Update (December 25, 2026): version 4.0

The app was redesigned as white frosted glass on a soft silver background with one blue highlight, plus an optional Dark theme. The owner does not want purple or violet anywhere in the app. The look is described in `GPT.md`; the drawing code is `Glass.kt`. New screens: a details panel beside the file list, Apps (extract, disable, enable), Settings, and a duplicate finder with a safe starting button.

Versions built today as signed releases with the same certificate as 3.3.8 (SHA-256 `e10b8920...bca81`): 4.0.0 (43) to 4.0.3 (46). **4.0.3 is the installed version** (APK SHA-256 `e9f70fe1b37bcef23a9f86e587173a1f07f9adf8258065b4c511860a4a33642e`). All four were installed on the TV (Android 12) through MB Files and Android's package installer, as updates over 3.3.8. APKs are in the sibling `builds` folder. The code is on the branch `version-4.0.3`. No 4.0 release has been published; the public download is 3.4.0 (published December 17, 2026).

Checked on the TV with disposable files and remote keys: folders, copy and paste, rename (keeps the ending), new folder, make and unpack ZIP, Trash and restore, search, sort, list and grid, photo viewer with zoom and turned photos, video preview, sound playback, and BACK out of every tool screen. AirPlay TV was extracted as one `.apk`, identical to the installed file; Monet (a split app) was extracted as `.apks`, and opening that file reached Android's update question, which was cancelled. The self-test (`app/src/debug`) passed on internal storage and USB, including reading small Word, Excel, CSV and PDF samples. Scrolling: median frame 10-11 ms, about 6 % late frames, 75 MB of memory.

Disable and enable: 4.0.0 failed on this TV with "OpenSSLRSAPrivateKey cannot be cast to RSAPrivateCrtKey", because Android 12 can read a saved RSA key back without its public half. Since 4.0.1 `Adb.kt` only uses `RSAPrivateKey` and a fixed public exponent, and the self-test covers a key that was saved and read back. After that a person at the TV allowed the debugging question for the test copy, and MB Files enabled and then disabled HTML Viewer (`com.android.htmlviewer`, disabled before the test and again after it); `pm list packages -d` confirmed both steps. The answer "Cancel" to that question has not been tested. The signed app has its own key, so Android asks once more there.

4.0.2 added more room above dialog buttons and plain blue instead of violet in the corner of the Dark background. 4.0.3 fixes three faults found on the TV: the Word, Excel and PowerPoint viewers showed an empty panel over the document (the old list now sits inside `scr.body`, so it has to be taken out of its own parent); after a mouse click the next remote key jumped to Internal storage (in touch mode Android parks the focus on the RecyclerView, see `Ui.cursorLost`); and a folder that could not be read left an empty copy behind.

Checked with 4.0.3 code on the TV: PDF, Word and Excel viewers, a mouse click followed by remote keys, ticking two files and pasting them, and Favorites. The self-test has 39 checks and all passed. The disposable test files and the `.debug` copy were removed from the TV afterwards.

Still not checked by hand: network servers, the photo and video editors, the PowerPoint viewer, moving or deleting several ticked files, the phone layout, and answering "Cancel" to the debugging question.

The TV is shared: check which app is in front before sending keys, and wait while somebody uses it.

## Update (December 25, 2026): version 4.1.0, File Manager Plus

The owner renamed the app to **File Manager Plus**, chose the glass folder icon, and asked for every function on phones too, with automatic detection of TV or phone and a manual choice in Settings. The package ID, signing key, repository name and release asset names did not change, so it installs as an update. Another app called "File Manager +" exists on Google Play; the icons differ, but the names are easy to confuse.

New files: `Device.kt` (detection and the setting), `Touch.kt` (zoom and swipe, button bar, wrapping buttons, fact card), `PhoneTest.kt` in `app/src/debug`. Rules for both kinds of device are in `GPT.md`.

Found by the new phone test and fixed: the PowerPoint viewer answered "The presentation has no slides" for every .pptx, also on the TV, because it read the slide's plain `id` instead of `r:id`. The editors' last buttons (Undo, Save, Close) were off the side of a phone screen; they now wrap onto several rows. White markers on the light trim bar could not be seen.

A phone does not let an app reach its own debugging service unless a computer ran `adb tcpip 5555` since the last restart. The Apps screen explains that and offers Android's App info page instead.

Checked: the self-test on the TV (41 checks, all passed) and all five parts of `PhoneTest` (all passed): list, tiles, actions, select, copy and paste, turning, Settings and the device choice, Apps, Trash, Network, Duplicates, text editor, photo and PDF gestures, spreadsheet, slides, Word, photo editor with crop, adjust, filter preview, draw and save, player, and video trimming. With the remote on the TV: the main screen with the new name, photo zoom and movement, and PowerPoint slides. With the remote on it, the trim bar was dark on blue; after the colour fix it is readable, and trimming a 6-second clip to 0:02-0:04 with remote keys saved the new file.

Installed on the TV on December 25, 2026 at 15:06, as an update from 4.0.3 through the file manager and the Android installer: 4.1.0 (47), opened without a crash. The debug app and all test files were removed from the TV afterwards.

Published on December 25, 2026 as GitHub release `v4.1.0` (latest), tag on commit ff184e3 of the branch `version-4.0.3`; the app code is the same as in 0425080, which the APK was built from. APK SHA-256 `68ee5b527b1921403edb744807b3bb1f7a54a9fe46f4242fc3a2db18fb870df7`. The public download was fetched without signing in and is identical to the tested file. The update from 3.4.0 through Check for updates was not tried on a device. On the same day `version-4.0.3` was merged into `main`.

In the video editor, DOWN from the trim bar lands on Set END here; Set START here is one step LEFT.

Still open: a real phone or tablet, network servers, disabling an app on a phone, and adding text in the photo editor by touch.

## Update (December 26, 2026): version 4.2.0, More apps

The owner wants every app to offer the other apps for download, with an optional uninstall. Settings has a new section at the end, **More apps**: YouTV Plus, Music Player, Apple TV Home and AirPlay TV (`MoreApps.kt`). An app that is not installed can be downloaded; an installed one opens a menu with Open, Update (only when there is a newer public version) and Uninstall. Package name and certificate of a download are checked before Android's installer opens, and Android asks before it installs or removes anything.

Settings now looks for newer versions of these apps when it opens, but only for the ones that are installed. The README says so.

Checked on the TV with a test build that had one extra small app in the list: download, install, Open, Uninstall, and the row's text after each step. The final build without that entry is installed on the TV. Not checked: phones, Android 5 to 7.0 (GitHub's certificates may be refused there), a download without internet.

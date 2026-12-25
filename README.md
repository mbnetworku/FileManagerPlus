<div align="center">

# File Manager Plus

### Your files. On your TV and your phone.

One app for **Android TV, phones and tablets**. It recognises the device and shows a remote-control or a touch layout, in a white frosted-glass design. (Formerly MB File Manager TV.)

<a href="https://github.com/mbnetworku/MBFileManagerTV/releases/latest/download/MBFileManagerTV.apk">
  <img src="docs/assets/download-apk.svg" alt="Download the latest Android APK" width="280" height="64">
</a>

**Android 5.0+ · ARM 32-bit & 64-bit · Current release: 3.4.0**

[Release notes](https://github.com/mbnetworku/MBFileManagerTV/releases/latest) · [Installation](#install-on-your-tv-or-phone) · [TV controls](#use-your-tv-remote) · [Security](SECURITY.md) · [Report a bug](https://github.com/mbnetworku/MBFileManagerTV/issues)

</div>

---

## Start with your files

Browse internal storage, USB drives, and supported SD cards. A details panel previews the file under the cursor and offers its actions one press away. Switch between a list and a grid, find a document, open a video, or copy files to another drive without leaving the app.

| Organize | Open & edit | Connect |
| --- | --- | --- |
| Copy, move, rename, and select multiple files | PDF, image, audio, and video viewers | SMB / Windows shares and NAS |
| Search, sort, favorites, and library categories | Office document previews and a text editor | FTP, FTPS, and SFTP servers |
| Trash with restore, plus a duplicate finder | Photo editing and video trim / shrink tools | WebDAV servers |
| ZIP creation and archive extraction | APK, APKM, APKS, and XAPK installation | Optional phone keyboard over your local network |
| Extract an installed app as an APK | Disable or enable apps, with your approval | |

**Next version, 4.1 (in this source code, not yet a download):** the new name and icon, a white frosted-glass design, a details panel with previews, a new Apps screen that can extract, disable, and enable apps, a Settings screen, a new photo viewer with zoom, turn, and slideshow, and a complete touch layout for phones and tablets.

**In 3.4.0:** check for updates inside the app, and extract installed apps from the Apps screen.

**In 3.3.9:** install ZIP-based APKM bundles through Android's installer, follow the device's appearance automatically, or choose Light or Dark yourself.

## Install on your TV or phone

1. **[Download MBFileManagerTV.apk](https://github.com/mbnetworku/MBFileManagerTV/releases/latest/download/MBFileManagerTV.apk).** This is the app installer; GitHub's “Source code” ZIP is for developers.
2. Transfer the APK to your TV's **Download** folder or a USB drive. On a phone, open it from Downloads.
3. Open the APK in your existing file manager. If Android asks, allow that file manager to install apps, then choose **Install** or **Update**.
4. Open **File Manager Plus** from your apps (version 3.4.0 is still called **MB File Manager TV**). Grant storage access when prompted so it can show and manage your files.

Install updates over the existing app using the same signing key. If Android rejects an update, check the error before uninstalling: uninstalling removes app settings and saved connections. Device-managed installation restrictions must be handled through the device's supported settings or administrator.

The release includes **ARM64 and ARMv7** native libraries. It does not include x86 emulator libraries. Storage access and USB write support depend on the Android version, device firmware, and drive format.

<details>
<summary><strong>Check your download</strong></summary>

Each release includes [SHA256SUMS.txt](https://github.com/mbnetworku/MBFileManagerTV/releases/latest/download/SHA256SUMS.txt). On Windows, run this in the folder containing the downloaded APK:

```powershell
Get-FileHash .\MBFileManagerTV.apk -Algorithm SHA256
```

Compare the result with the checksum file from the same release. Matching values confirm that the download matches that release asset; they are not a malware scan.

</details>

## Use your TV remote

| Control | Action |
| --- | --- |
| Direction buttons | Move between files, folders, and controls |
| Right on a file | Go to the details panel with its actions; Left goes back |
| Left on a file | Go to the side panel with drives, library, and tools |
| Up on the first file | Go to the toolbar; Down goes back to the file |
| OK / Select | Open the highlighted item or activate a button |
| Hold OK, or press Menu / Info on a file | Show its actions |
| Back | Close the current dialog or selection; in normal folder browsing, go up one folder |
| Select in the toolbar | Enter multi-select, then press OK on the files you want |
| Side panel | Open drives, library views, Apps, Network, Duplicates, Trash, and Settings |

On a phone, tap to open and hold an item for its actions.

### Copy or move a file

1. Highlight a file and choose **Copy** or **Move** from its actions. Use **Select** first for several files.
2. Open the destination folder, including a USB drive if needed.
3. Choose **Paste**. If names clash, choose **Replace**, **Skip**, or **Keep both**.
4. Wait for the transfer to finish before unplugging a drive. Use the progress dialog to cancel a running transfer.

Local moves remove a source only after its copy succeeds. Local replacements stage the new file before replacing the old one, so they need extra free space. Keep backups of important files; **Delete forever** and **Empty Trash** cannot be undone by the app.

### Use it on a phone or tablet

| Touch | What it does |
| --- | --- |
| Tap | Open a file or folder |
| Three dots, or hold a file | Preview, facts, and every action for that file |
| Menu button at the top left | Drives, folders, library, and tools |
| Tick box at the top | Select several files, then use the buttons at the bottom |
| Swipe, pinch, or double tap | Next page or picture, and zoom, in the photo and PDF viewers |
| Drag | Crop, draw, and place text in the photo editor; choose the part to keep in the video editor; scroll a spreadsheet |

### TV or phone layout

The app finds out by itself whether it runs on a TV. If it gets that wrong, for example on a TV box that calls itself a tablet, open **Settings → Device type** and choose **TV with a remote control** or **Phone or tablet with touch**. The change takes effect at once.

### Choose your appearance

Open **Settings → Theme** in the side panel (version 4.1):

| Setting | Result |
| --- | --- |
| White glass (standard) | White frosted panels on a soft silver background |
| Dark | Smoke-coloured glass on a dark background |

The app always starts with White glass and does not follow the device's dark setting. On Android 12 and newer, the screen behind a menu is blurred; older versions use a more solid menu instead.

### Extract, disable, or enable an app

Open **Apps** in the side panel and choose an app (version 4.1):

- **Extract** saves a copy of the installed app. A normal app becomes one `.apk`; an app made of several parts becomes one `.apks` file. Choose internal storage (`Download/Extracted Apps`) or a USB drive. Only share apps you are allowed to share.
- **Disable** stops an app and hides it without removing its data. **Enable** brings it back. Android does not let a normal app do this, so File Manager Plus uses the device's own debugging service: turn on USB or network debugging in Developer options, then choose **Allow** when Android asks. [What this permission means](SECURITY.md).
- On a **phone**, that service is closed to apps until a computer opens it once with `adb tcpip 5555`, and it closes again when the phone restarts. Without a computer, the app opens Android's own App info page, where many built-in apps can be disabled.
- The home screen, keyboard, Settings, and core system apps are protected and cannot be disabled here.

### Install an APKM, APKS, or XAPK

Open the file, or choose **Install** from its actions. File Manager Plus sends the base and split APKs to Android as one installation session. Review Android's confirmation to finish.

This supports **ZIP-based files**. Older encrypted APKM formats are not supported. Android checks package signatures and device compatibility; installing a bundle does not make a phone-only app suitable for a TV remote.

## File formats and network connections

| Type | Included support | Limits to know |
| --- | --- | --- |
| Archives | Read / extract ZIP, RAR / RAR5, 7z, TAR, and other libarchive-supported formats; create ZIP | RAR and 7z creation are not included; archive compatibility varies |
| PDF | Built-in PDF viewer | Password-protected PDFs are not supported |
| Office | DOCX, XLSX, PPTX, OpenDocument, and CSV previews | Basic viewing; complex layouts may differ from the original; not a full Office editor |
| Media | Image, music, and video playback; photo and video tools | Playback and export depend on device codecs and resources |
| Network | SMB, FTP, FTPS, SFTP, and WebDAV | Requires your own server, address, and credentials |

Open **Network & Cloud** from the navigation or More menu to add a server. Google Drive, Dropbox, and OneDrive OAuth connections are **not included**. Review the [network and credential limitations](SECURITY.md#network-and-saved-credentials) before using sensitive accounts.

## Permissions and security

| Access | Why the app requests it |
| --- | --- |
| Files / all-files access | Browse and manage shared storage, including supported removable drives |
| Network / Wi-Fi information | Reach configured servers and support local phone input |
| Foreground service / wake lock | Keep long file transfers running |
| Install / delete packages | Hand app installation and removal to Android's system flows |
| See installed apps | List apps in the Apps screen |
| Debugging approval (optional) | Disable or enable an app you choose; asked only when you use it |

Read the [security policy](SECURITY.md) for download verification, current limitations, and private vulnerability reporting. For ordinary crashes, layout issues, or failed operations, [open a bug report](https://github.com/mbnetworku/MBFileManagerTV/issues/new) with the app version, Android version, steps, and exact error. Remove personal filenames and credentials from screenshots or logs.

## Release and test status

**3.4.0 is the current download.** Version **4.1** is in this source code and builds as a signed release; it is not published yet.

Checks on one Android 12 TV, with disposable files and remote keys: opening folders, copy and paste, rename, new folder, make and unpack ZIP, Trash and restore, search, sort, list and grid view, selecting several files, favorites, photo, PDF, Word and Excel viewers, video preview and trimming, sound playback, extracting single-file and split apps, and disabling and enabling an app. The built-in self-test also passes on internal and USB storage.

The touch layout of 4.1 was checked by an automatic test on a phone-sized display in memory: browsing, actions, selecting, copy and paste, tiles, turning the phone, Settings and the device choice, Apps, photo and PDF gestures, spreadsheet, slides, Word, the photo editor, and video trimming. **It has not been used on a real phone yet.**

Still without a hands-on check: a real phone or tablet, network servers, disabling an app on a phone, and interrupted file replacement. See [AI_MEMORY.md](AI_MEMORY.md) for dated evidence and remaining checks.

## Build from source

The app code is Kotlin with Android Views. Archive handling uses native libarchive; AndroidX, Media3, and networking libraries provide additional functionality.

1. Install **JDK 17**, **Gradle 8.7**, **Android SDK Platform 34**, and **Build Tools 34.0.0**.
2. Clone this repository and configure the SDK location in your local `local.properties` file (`sdk.dir=...`).
3. From the project root, run `gradle assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`; the debug app uses a separate `.debug` application ID.
4. For a signed release, configure your own `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, then run `gradle assembleRelease`.

There is no Gradle wrapper in this repository. `build.cmd` contains the maintainer's Windows paths; edit those for your machine or use your installed Gradle directly. The checked-in `gradle.properties` uses the Windows certificate store; on other operating systems, remove its `WINDOWS-ROOT` trust-store overrides in your local checkout.

Release output: `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties`, the current build uses debug signing, which cannot update an installation signed with the project's release key. Never commit signing keys, passwords, or local SDK settings.

[Contributor notes](GPT.md) · [Test history](AI_MEMORY.md) · [Release publishing guide](docs/RELEASING.md) · [Security policy](SECURITY.md)

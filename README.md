<div align="center">

<img src="docs/assets/banner.svg" alt="File Manager Plus: your files on Android TV, phones and tablets" width="100%">

### One file manager for Android TV, phones and tablets

Browse, copy, archive, read documents, connect to servers, and extract or disable apps. Use a remote on your TV, or your finger on a phone or tablet.

<a href="https://github.com/mbnetworku/FileManagerPlus/releases/latest/download/MBFileManagerTV.apk">
  <img src="docs/assets/download-apk.svg" alt="Download the latest Android APK" width="280" height="64">
</a>

Current release **4.1.0** · Android 5.0 or newer · ARM 32-bit and 64-bit · [All releases](https://github.com/mbnetworku/FileManagerPlus/releases)

[Install](#install) · [Use it](#use-it) · [Features](#features) · [Security](SECURITY.md) · [Report a bug](https://github.com/mbnetworku/FileManagerPlus/issues)

</div>

---

## Why File Manager Plus

- **One app, two layouts.** On a TV it shows a remote-control layout; on a phone or tablet, a touch layout. It detects the device by itself, and you can change that in **Settings → Device type**.
- **The same functions in both.** The phone layout has been checked by an automatic test on a phone-sized screen. It has not yet been used on a real phone; see [Status](#status).
- **Your files and your servers.** Browse internal storage, USB drives, and SD cards, and connect to SMB, FTP, FTPS, SFTP, and WebDAV servers that you run or have access to.
- **Clear about limits.** The [security policy](SECURITY.md) lists what is not yet encrypted or verified, and the [test history](AI_MEMORY.md) lists what has been tested on a device.

## Features

| Files | Documents and media | Connections and apps |
| --- | --- | --- |
| Copy, move, rename, and select many files | PDF, image, audio, and video viewers | SMB / Windows shares and NAS |
| Search, sort, favorites, and library categories | Office previews (DOCX, XLSX, PPTX, OpenDocument, CSV) and a text editor | FTP, FTPS, SFTP, and WebDAV servers |
| Trash with restore, and a duplicate finder | Photo editing; video trim and shrink | Optional phone keyboard over your local network |
| ZIP creation and archive extraction | APK, APKM, APKS, and XAPK installation | Extract, disable, or enable installed apps, with your approval |

On a TV, a details panel previews the file under the cursor and shows its actions. On a phone or tablet, the three dots next to each file do the same. Switch between list and grid views, and copy files to another drive without leaving the app.

## What's new in 4.1.0

- **New name and icon:** File Manager Plus, with a glass folder icon.
- **New look:** white frosted glass with one blue highlight. A Dark theme is in **Settings → Theme**.
- **Phones and tablets:** a complete touch layout, with swipe, pinch to zoom, and touch editing of photos and videos.
- **Apps screen:** extract an installed app as an `.apk` (or `.apks` for an app in several parts), and disable or enable it.
- **Fixed:** PowerPoint (`.pptx`) files did not open; the viewer said "The presentation has no slides".

Earlier: 3.4.0 added update checks inside the app, and 3.3.9 added APKM installation.

## Install

1. **[Download MBFileManagerTV.apk](https://github.com/mbnetworku/FileManagerPlus/releases/latest/download/MBFileManagerTV.apk).** This is the app installer. GitHub's "Source code" ZIP is for developers.
2. Copy the APK to your TV's **Download** folder or a USB drive. On a phone, open it from Downloads.
3. Open the APK in your file manager. If Android asks, allow that app to install apps, then choose **Install** or **Update**.
4. Open **File Manager Plus** and grant storage access when asked. Versions up to 3.4.0 were called **MB File Manager TV**.

Updates install over the existing app with the same signing key. If Android rejects an update, read the error before you uninstall: uninstalling deletes app settings and saved connections. Restrictions set by a device's administrator must be changed through that administrator.

The release includes ARM64 and ARMv7 native libraries, but no x86 emulator libraries. Storage access and USB writing depend on the Android version, the device firmware, and the drive format.

<details>
<summary><strong>Check your download</strong></summary>

Each release includes [SHA256SUMS.txt](https://github.com/mbnetworku/FileManagerPlus/releases/latest/download/SHA256SUMS.txt). On Windows, run this in the folder with the downloaded APK:

```powershell
Get-FileHash .\MBFileManagerTV.apk -Algorithm SHA256
```

Compare the result with the checksum file from the same release. A match confirms that your copy is the release asset. It is not a malware scan.

</details>

## Use it

### On a TV with a remote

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

### On a phone or tablet

| Touch | What it does |
| --- | --- |
| Tap | Open a file or folder |
| Three dots, or hold a file | Preview, facts, and every action for that file |
| Menu button at the top left | Drives, folders, library, and tools |
| Tick box at the top | Select several files, then use the buttons at the bottom |
| Swipe, pinch, or double tap | Next page or picture, and zoom, in the photo and PDF viewers |
| Drag | Crop, draw, and place text in the photo editor; choose the part to keep in the video editor; scroll a spreadsheet |

### Layout and appearance

The app decides by itself whether it runs on a TV, using the device's TV mode and features, its touchscreen, battery, and phone hardware. If it guesses wrong, for example on a TV box that calls itself a tablet, open **Settings → Device type** and choose **TV with a remote control** or **Phone or tablet with touch**. The change applies at once.

Open **Settings → Theme** to choose **White glass** (the standard) or **Dark**. The app always starts with White glass and does not follow the device's dark setting. On Android 12 and newer, the screen behind a menu is blurred; older versions use a more solid menu.

### Copy or move a file

1. Highlight a file and choose **Copy** or **Move** from its actions. Use **Select** first for several files.
2. Open the destination folder, including a USB drive if needed.
3. Choose **Paste**. If names clash, choose **Replace**, **Skip**, or **Keep both**.
4. Wait for the transfer to finish before unplugging a drive. Use the progress dialog to cancel a running transfer.

Local moves remove the source only after its copy succeeds. Local replacements stage the new file before replacing the old one, so they need extra free space. Keep backups of important files: **Delete forever** and **Empty Trash** cannot be undone.

### Extract, disable, or enable an app

Open **Apps** in the side panel and choose an app:

- **Extract** saves a copy of the installed app. A normal app becomes one `.apk`; an app made of several parts becomes one `.apks` file. Choose internal storage (`Download/Extracted Apps`) or a USB drive. Only share apps you are allowed to share.
- **Disable** stops an app and hides it without removing its data. **Enable** brings it back. Android does not let a normal app do this, so File Manager Plus uses the device's own debugging service. Turn on USB or network debugging in Developer options, then choose **Allow** when Android asks. [What this permission means](SECURITY.md#file-and-package-access).
- On a **phone**, that service is closed to apps until a computer opens it once with `adb tcpip 5555`, and it closes again when the phone restarts. Without a computer, the app opens Android's App info page, where many built-in apps can be disabled.
- The home screen, keyboard, Settings, and core system apps are protected and cannot be disabled here.

### Install an APKM, APKS, or XAPK

Open the file, or choose **Install** from its actions. File Manager Plus sends the base and split APKs to Android as one installation session, and you review Android's confirmation to finish. ZIP-based bundles are supported; older encrypted APKM files are not. Installing a bundle does not make a phone-only app suitable for a TV remote.

## Formats and connections

| Type | Included support | Limits to know |
| --- | --- | --- |
| Archives | Read and extract ZIP, RAR / RAR5, 7z, TAR, and other formats supported by libarchive; create ZIP | RAR and 7z creation are not included; compatibility varies |
| PDF | Built-in PDF viewer | Password-protected PDFs are not supported |
| Office | DOCX, XLSX, PPTX, OpenDocument, and CSV previews | Basic viewing; complex layouts may differ; not a full Office editor |
| Media | Image, music, and video playback; photo and video tools | Playback and export depend on device codecs and resources |
| Network | SMB, FTP, FTPS, SFTP, and WebDAV | Requires your own server, address, and credentials |

Open **Network & Cloud** from the navigation or More menu to add a server. Google Drive, Dropbox, and OneDrive connections are **not included**. Read the [network and credential limits](SECURITY.md#network-and-saved-credentials) before you use sensitive accounts.

## Security and permissions

| Access | Why the app requests it |
| --- | --- |
| Files / all-files access | Browse and manage shared storage, including supported removable drives |
| Network / Wi-Fi information | Reach configured servers and support local phone input |
| Foreground service / wake lock | Keep long file transfers running |
| Install / delete packages | Hand app installation and removal to Android's system flows |
| See installed apps | List apps in the Apps screen |
| Debugging approval (optional) | Disable or enable an app you choose; asked only when you use it |

Known limits, from the [security policy](SECURITY.md):

- Plain FTP, HTTP WebDAV, and the phone keyboard bridge are **not encrypted**. Use them only on a network you trust.
- SFTP does **not yet verify** the server's host key.
- FTPS does not explicitly check the server's hostname in the app.
- Saved passwords are encrypted with the Android Keystore where it is available (Android 6.0 and newer). Otherwise they are stored as reversible Base64, which is not encryption.

To report a vulnerability, use [private reporting](https://github.com/mbnetworku/FileManagerPlus/security/advisories/new) rather than a public issue. For crashes, layout problems, or failed operations, [open an issue](https://github.com/mbnetworku/FileManagerPlus/issues/new) with the app version, Android version, steps, and the exact error. Remove personal file names and credentials from screenshots and logs.

## Status

**4.1.0 is the current download.** It is signed with the same key as the earlier releases, so it installs as an update over them.

Checked on one Android 12 TV with disposable files and remote keys: opening folders, copy and paste, rename, new folder, make and unpack ZIP, Trash and restore, search, sort, list and grid view, selecting several files, favorites, photo, PDF, Word and Excel viewers, video preview and trimming, sound playback, extracting single-file and split apps, and disabling and enabling an app. The built-in self-test also passes on internal and USB storage.

The phone layout was checked by an automatic test on a phone-sized display that exists only in memory: browsing, actions, selecting, copy and paste, turning the phone, Settings and the device choice, Apps, photo and PDF gestures, spreadsheet, slides, Word, the photo editor, and video trimming. **It has not been used on a real phone yet.**

Still without a hands-on check: a real phone or tablet, network servers, disabling an app on a phone, adding text to a photo by touch, and interrupted file replacement. [AI_MEMORY.md](AI_MEMORY.md) has the dated evidence and the remaining checks.

## Build from source

The app is written in Kotlin with Android Views. Archives use the native libarchive library; AndroidX, Media3, and networking libraries provide the rest.

1. Install **JDK 17**, **Gradle 8.7**, **Android SDK Platform 34**, and **Build Tools 34.0.0**.
2. Clone this repository and set the SDK location in a local `local.properties` file (`sdk.dir=...`).
3. From the project root, run `gradle assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`. The debug app has its own `.debug` application ID.
4. For a signed release, create your own `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, then run `gradle assembleRelease`.

There is no Gradle wrapper. `build.cmd` contains the maintainer's Windows paths; edit them for your machine, or call your installed Gradle directly. On systems other than Windows, remove the `WINDOWS-ROOT` trust-store setting from `gradle.properties` in your local copy.

The release output is `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties`, the build uses debug signing, which cannot update an installation signed with the project's release key. Never commit signing keys, passwords, or local SDK settings.

## Documentation

- [Security policy](SECURITY.md): reporting, permissions, and current limits
- [Release guide](docs/RELEASING.md): how a release is published and checked
- [Test history](AI_MEMORY.md): dated test results and open checks
- [Developer notes](GPT.md): design rules, file map, and test commands

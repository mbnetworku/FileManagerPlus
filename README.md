<div align="center">

<img src="docs/assets/banner.svg" alt="File Manager Plus: your files on Android TV, phones and tablets" width="100%">

### One file manager for Android TV, phones and tablets

Browse your files, copy and move them, open documents and photos, play videos, connect to network computers and servers, and extract or disable apps.

<a href="https://github.com/mbnetworku/FileManagerPlus/releases/latest/download/MBFileManagerTV.apk">
  <img src="docs/assets/download-apk.svg" alt="Download the latest Android APK" width="280" height="64">
</a>

**Version 4.2.0** · Android 5.0+ · ARM 32/64-bit · [All releases](https://github.com/mbnetworku/FileManagerPlus/releases)

[Install](#install) · [Use it](#use-it) · [Network](#connect-to-a-network-computer-or-server) · [Help](#help) · [Security](SECURITY.md) · [Report a problem](https://github.com/mbnetworku/FileManagerPlus/issues/new)

</div>

---

## What you can do

- **Manage files:** copy, move, rename, search, sort, and mark favorites. Make ZIP files and unpack them. Undo deletions from Trash.
- **Open and check files:** photos, PDF, Word, Excel, PowerPoint, OpenDocument, CSV, music, and video.
- **Edit media:** rotate, crop, adjust, filter, draw on, and add text to photos. Trim and shrink videos.
- **Free up space:** find duplicate files.
- **Use network storage:** open shares on a Windows PC or NAS, and FTP, FTPS, SFTP, and WebDAV servers.
- **Manage apps:** see installed apps, save an app as a file, and disable or enable it.

On a TV you use the remote. On a phone or tablet you use your finger. The app picks the right layout by itself, and both layouts offer the same functions.

## Install

1. **Download** [MBFileManagerTV.apk](https://github.com/mbnetworku/FileManagerPlus/releases/latest/download/MBFileManagerTV.apk) from the latest release. This is the app installer. GitHub's "Source code" ZIP is for developers.
2. **Copy it to your device.** On a TV, put the file in the **Download** folder, for example from a USB drive. On a phone, open it from Downloads.
3. **Open it in your file manager.** If Android asks, allow that file manager to install apps, then choose **Install**.
4. **Open File Manager Plus.** When it asks you to **Allow all files**, allow it. Without this permission the app cannot see every folder.

### Updating

Install a newer APK over the existing app and your settings and saved connections stay. You can also open **Settings → Check for updates**. The app downloads the newest release from GitHub, checks it against the published SHA-256 checksum, and then opens Android's installer.

Uninstalling the app removes its settings and saved connections. Before you uninstall, open **Settings → App control** and choose **Remove** to forget the debugging approval.

## Use it

### On a TV with a remote

| Control | Action |
| --- | --- |
| Direction buttons | Move between files, folders, and controls |
| Right on a file | Go to the details panel with its actions; Left goes back |
| Left on a file | Go to the side panel with drives, library, and tools |
| Up on the first file | Go to the toolbar; Down goes back to the file |
| OK / Select | Open the highlighted item or press the highlighted button |
| Hold OK, or press Menu / Info on a file | Show its actions |
| Back | Close the current dialog or selection; in a folder, go up one level |
| Select in the toolbar | Start selecting, then press OK on each file you want |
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

### Copy or move files

1. Choose **Copy** or **Move** from a file's actions. Select several files first if you need to.
2. Open the destination folder, including a USB drive if needed.
3. Choose **Paste**. If a name is already used, choose **Replace**, **Skip**, or **Keep both**.
4. Wait for the transfer to finish before you unplug a drive. To stop a transfer, cancel it in the progress dialog.

A move removes the original only after the copy has succeeded. Replacing a file needs some free space while the new copy is made.

### Deleting and Trash

Deleted files go to **Trash**, a hidden `.mbfm_trash` folder on the same drive, so you can restore them. In Trash you can choose **Restore**, **Restore all**, **Delete forever**, or **Empty trash**. Delete forever and Empty trash cannot be undone, so keep backups of important files.

### Settings

| Setting | What it does |
| --- | --- |
| Device type | **Automatic** detects a TV or a phone by itself. If it guesses wrong, choose **TV with a remote control** or **Phone or tablet with touch**. |
| Theme | **White glass** (standard) or **Dark**. The app does not follow your device's dark mode. |
| App control | Shows whether the app may disable and enable apps. **Remove** forgets that approval. |
| Check for updates | Looks for a newer release on GitHub. |
| More apps | Our other free apps: YouTV Plus, Music Player, Apple TV Home and AirPlay TV. Download, open, update or uninstall them. |

The version number is shown at the top of the Settings screen.

## Connect to a network computer or server

1. Open **Network** from the side panel (on a phone, from the menu).
2. Choose **Scan network** to look for file-sharing computers and servers on your Wi-Fi, or choose **Add connection** to enter one yourself.
3. Choose the type: **SMB** for Windows PCs and most NAS devices, or **FTP**, **FTPS**, **SFTP**, or **WebDAV** for servers. Enter the address, username, password, and the folder to open.

On a TV, the connection form shows a web address. Open it on your phone on the same Wi-Fi to type the details with the phone's keyboard.

**Choose an encrypted type when you can.** FTP, and WebDAV over `http://`, send your password and files without encryption. Prefer SFTP, FTPS, or WebDAV over `https://`. Google Drive, Dropbox, and OneDrive are not included.

## Apps

Open **Apps** from the side panel (on a phone, from the menu).

- **Extract APK to Download:** saves an installed app as an `.apk` file in `Download/Extracted Apps` (or `Extracted Apps` on a USB drive). An app split into several parts is saved as one `.apks` file. Share only apps you are allowed to share.
- **Disable and enable:** Disable hides an app without deleting its data; Enable brings it back. The home screen, keyboard, Settings, and core system apps are protected and cannot be disabled here.
- **On a TV:** Android does not let a normal app disable other apps. Turn on USB debugging or network debugging in Developer options, then choose **Allow** when Android asks. Remove the approval any time in **Settings → App control**, or revoke USB debugging authorizations in Developer options.
- **On a phone:** open the app's App info page and use Android's own **Disable** button, which many built-in apps offer. For any app, connect the phone to a computer once after each restart and run `adb tcpip 5555` as the app explains.

## Supported files

| Type | Included support | Limits to know |
| --- | --- | --- |
| Archives | Read and unpack ZIP, RAR, 7z, TAR, and other common formats; make ZIP files | Making RAR and 7z files is not included; compatibility varies |
| PDF | Built-in viewer | Password-protected PDFs cannot be opened |
| Office | Word, Excel, PowerPoint, OpenDocument, and CSV previews | Basic viewing; complex layouts may differ; this is not a full Office editor |
| Media | Image, music, and video playback; photo and video editing | Playback depends on the device's codecs and resources |
| Apps | Install APK, APKM, APKS, and XAPK files | ZIP-based bundles only; older encrypted APKM files are not supported |

## Privacy and permissions

| Permission | Why the app needs it |
| --- | --- |
| All files access ("Allow all files") | See and manage files in every folder, including USB drives and SD cards |
| Network and Wi-Fi information | Reach your network servers and show the phone address on your Wi-Fi |
| Internet | Connect to the servers you add, and to GitHub for updates and our other apps (see below) |
| Install and remove apps | Hand installing and uninstalling to Android's own screens |
| Keep running in the background | Keep long copies and moves going |
| Debugging approval (optional) | Only used when you disable or enable an app; Android asks you first |

The app has no ads and no analytics libraries. It contacts GitHub when you choose Check for updates, when you download one of our other apps, and when you open Settings while one of them is installed, to see if it has a newer version. It also contacts the servers you add.

## Security limits

These are limits of the current version, not finished fixes. The [security policy](SECURITY.md) has the details.

- Plain FTP and WebDAV over `http://` are **not encrypted**. Use them only on a network you trust.
- SFTP does **not yet check** the server's identity (its host key), so use it only with servers you trust.
- FTPS does not check the server's name in the app.
- Saved passwords are encrypted with the Android Keystore on Android 6.0 and newer. On older versions they are stored without real encryption.
- The phone address shown on the TV is not encrypted. Use it only on your own Wi-Fi.

## Help

**Android says the update cannot be installed.** Read the message Android shows. All recent releases use the same signing key, so they install over each other. If you must uninstall, first write down your saved connections, because uninstalling deletes them.

**The TV uses the phone layout, or the phone uses the TV layout.** Open **Settings → Device type** and choose the right one.

**The app says debugging is needed to disable an app.** That is expected. See [Apps](#apps).

**I cannot see an SD card or USB drive, or I cannot write to it.** Allow all files for the app. When the app asks to allow writing to a USB drive, choose **Allow**.

**Scan network found nothing.** Check that the TV or phone is on the same Wi-Fi or network as the computer or NAS, and that file sharing is turned on there.

**I deleted something by mistake.** Open **Trash** and choose **Restore**. Items are gone for good only after **Delete forever** or **Empty trash**.

**Word, Excel, or PowerPoint files look different.** The viewers show the content, but not every layout detail. They are not full Office editors.

**How do I report a problem?** [Open an issue](https://github.com/mbnetworku/FileManagerPlus/issues/new) and include the app version (shown at the top of Settings), your Android version and device, the steps you took, and the exact error text. Remove personal file names and passwords from screenshots. For a security problem, use [private reporting](https://github.com/mbnetworku/FileManagerPlus/security/advisories/new) instead of an issue.

## Compatibility

| Item | Requirement |
| --- | --- |
| Android | 5.0 (Lollipop) or newer |
| Processor | 32-bit or 64-bit ARM. Intel and x86 devices and emulators are not included. |
| Devices | Android TV with a remote control; phones and tablets with touch |
| Storage | Internal storage, USB drives, and SD cards; USB writing depends on the Android version, the firmware, and the drive format |

**What has been tested so far**

- **An Android 12 TV with a remote control:** the main functions, the viewers, video trimming, extracting and disabling apps, and the built-in self-test.
- **A phone-sized screen, in an automated test:** the touch layout. It has not yet been used on a real phone or tablet.
- **Not yet checked by hand:** network servers, interrupted file replacement, and adding text to a photo by touch.

[AI_MEMORY.md](AI_MEMORY.md) has the dated test results.

## For developers

[Build from source](docs/BUILDING.md) · [Developer notes](GPT.md) · [Test history](AI_MEMORY.md) · [Release guide](docs/RELEASING.md) · [Security policy](SECURITY.md)

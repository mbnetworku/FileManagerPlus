# Building File Manager Plus from source

This page is for developers. To use the app, download the APK from the [releases page](https://github.com/mbnetworku/FileManagerPlus/releases) instead.

The app is written in Kotlin with Android Views. Archives use the native libarchive library. AndroidX, Media3, OkHttp, JSch, jCIFS, and Apache Commons Net provide the rest.

## Requirements

- JDK 17
- Gradle 8.7. The repository has no Gradle wrapper, so install Gradle yourself.
- Android SDK Platform 34 and Build Tools 34.0.0

## Debug build

1. Clone the repository.
2. Create a `local.properties` file in the project root with `sdk.dir=` set to your Android SDK folder.
3. Run `gradle assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`.

The debug app has its own package name, with the suffix `.debug`, so it can be installed next to the release app.

## Windows: build.cmd

`build.cmd assembleDebug` or `build.cmd assembleRelease` runs Gradle and writes the result to `build.log`. The last line of that file is `exit=` followed by the result code.

Put your own paths in a file called `build.local.cmd` in the project root. Git ignores that file. For example:

```bat
set JAVA_HOME=C:\path\to\jdk-17
set GRADLE_USER_HOME=C:\path\to\gradle-cache
set GRADLE=C:\path\to\gradle-8.7\bin\gradle.bat
```

If `build.local.cmd` does not exist, `build.cmd` uses `gradle` from your PATH and the `JAVA_HOME` you have set.

## Release build

1. Create a `keystore.properties` file in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.
2. Run `gradle assembleRelease`. The output is `app/build/outputs/apk/release/app-release.apk`.

Without `keystore.properties`, the release build uses debug signing. A debug-signed app cannot update an installation signed with the project's release key, so do not publish that build as an update.

Never commit signing keys, keystore passwords or local settings.

## Other systems

`gradle.properties` sets the Windows certificate store (`WINDOWS-ROOT`) for secure connections. On macOS or Linux, remove that line from your local copy.

## Tests

Debug builds include a self-test that needs no screen, and a phone-layout test that runs on a display that exists only in memory. The commands are in [GPT.md](../GPT.md). The results of past runs are in [AI_MEMORY.md](../AI_MEMORY.md).

## Publishing a release

See [docs/RELEASING.md](RELEASING.md).

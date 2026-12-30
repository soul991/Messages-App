<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_v2.png" width="88" alt="Messages app icon">

# Messages

Messages is an open-source SMS and MMS app for Android 8.0 and later. Search conversations, schedule texts, send voice clips, and use rules to sort messages into folders. Basic filtering runs on the device. You can also lock individual chats and create encrypted backups.

[Releases](https://github.com/soul991/Messages-App/releases) · [Report an issue](https://github.com/soul991/Messages-App/issues) · [Privacy and terms](https://soul991.github.io/messages-site/)

## Install

**Version 1.0.0 is for fresh installations.** The older v1.2.1 and v2.5.3 APKs use different signing certificates and higher version codes. Keep those installations, their data, and recovery credentials intact. Use a separate device if you already have one of those versions.

1. Download `Messages.apk` from the [latest stable release](https://github.com/soul991/Messages-App/releases/latest). Compare its SHA-256 checksum with `SHA256SUMS` from the same release.
2. Open the APK and follow Android’s installation prompts.
3. Open Messages and select it as your default SMS app when prompted. MMS requires mobile data and carrier support on the selected SIM.

### Get updates

Open **Settings → About → Check for updates**. You can also enable weekly checks on unmetered networks under **App updates**. Checks contact GitHub without signing in.

Choose **Download**, then **Install**. Messages checks the file’s digest, package, signing certificate, version, and Android compatibility. Android may ask you to allow installations from Messages. You confirm the installation in the system installer.

## Back up and restore

Keep the original device, your recovery credentials, and a known good backup until you have checked the restored conversations and attachments. **Check backup** verifies the header and key. Only a full restore can confirm that all your content is recoverable.

- Backup size depends on available memory. Locked attachments count even when you exclude regular media. Historical MMS imports retain one primary attachment per message.
- Restoring adds to existing data. If interrupted, the app may retain completed entries. Retry with the same backup and finish any pending locked restore first.
- A different locked-space credential can cause protected content to be skipped. Unlocking a chat leaves previously removed SMS entries local to Messages, so other SMS apps may not display them.
- Google Drive backups use the app’s private data folder. Use the same Google account and app configuration to recover them.

## Build and test

Install JDK 17, Android SDK Platform 35, and Android Build Tools 34. Set `ANDROID_HOME` or configure `sdk.dir` in your local `local.properties`. Use the included Gradle wrapper. On Windows, replace `./gradlew` with `.\gradlew.bat`.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :core-messaging:testDebugUnitTest :design-system:testDebugUnitTest :protection-engine:test
./gradlew :app:lintDebug :core-messaging:lintDebug :design-system:lintDebug
```

The debug package is `com.messages.app.debug`. For Drive integration, register the build’s package name and signing certificate SHA-1 as an Android OAuth client in the appropriate Google Cloud project. Changing projects can make older backups inaccessible.

| Module | Purpose |
| --- | --- |
| [app](app/) | Android app, permissions, and system integrations |
| [core-messaging](core-messaging/) | Message storage, migrations, and backups |
| [design-system](design-system/) | Shared Compose components and themes |
| [protection-engine](protection-engine/) | Local filtering rules and classifier |
| [macrobenchmark](macrobenchmark/) | Performance tests and baseline profiles |

### Release builds

Keep keys and credentials outside the repository. For Gradle signing, supply `MESSAGES_STOREFILE`, `MESSAGES_STOREPASSWORD`, `MESSAGES_KEYALIAS`, and `MESSAGES_KEYPASSWORD` through a protected environment. Run `./gradlew -PrequireSigning=true :app:assembleRelease`. See [the signing configuration](app/build.gradle.kts) for local setup.

Keep Gradle dependency verification enabled. Run `./gradlew :app:shippedDependencies` and `python scripts/scan-dependencies.py`. Review shipped and build dependencies, [advisory exceptions](gradle/accepted-advisories.json), and [verification metadata](gradle/verification-metadata.xml) before release.

With Android Build Tools 36 and Bash, set `EXPECTED_CERT_SHA256` to the approved signer fingerprint and run `bash scripts/verify-release-artifact.sh /path/to/Messages.apk`.

For future updates, keep the package and signing identity, increase both version fields, and tag the release with its version. Publish one signed universal `Messages.apk` (up to 150 MiB) and `SHA256SUMS`. The updater requires a public latest stable release and a matching SHA-256 digest in GitHub’s asset metadata.

## Contributing

Include the Android version, steps to reproduce, and expected behavior in bug reports. Use synthetic messages for examples and tests. Remove phone numbers, message contents, and account details from screenshots and logs.

## License

Messages is licensed under the [GNU General Public License v3.0](LICENSE). See the [third-party notices](THIRD_PARTY_NOTICES.md) and [Inter font license](design-system/NOTICE).

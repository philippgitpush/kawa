# Kawa

> **Disclaimer:** Kawa is a personal research and hobby project. It is not sold or distributed
> anywhere else — this repository is the only official place to get it. Kawa is provided as-is
> and must not be used for anything illegal.

Kawa is a media browser and player for Android TV. It has no built-in sources and no built-in
content: everything it shows comes from **source repositories that you add yourself**.

Kawa is made for the couch. It is easy to navigate with a normal TV remote and lets you
configure which sources it uses, how they are displayed, and what appears on your home screen.

## How it works

Kawa is a blank shell that you configure.

1. You add one or more **source repositories** (links to configuration files).
2. Kawa loads the definitions from those repositories.
3. You choose which sources are enabled and how they are used.
4. Kawa browses and plays media from the sources **you** configured.

Kawa does not host, provide, sell, or recommend any sources. It also does not include any
links, catalogs, or media. What you add and how you use it is entirely up to you.

## Install

1. Download the latest `kawa-*.apk` from the **Releases** page.
2. Copy the APK to your TV (via ADB, a USB stick or a file transfer app).
3. Open the APK with a file manager on the TV and confirm the installation.
4. If Android asks, allow installing apps from that file manager under **Settings → Security
   & restrictions → Unknown sources** (wording may differ by device).
5. Open **Kawa** from your apps list.

## Add your sources

1. Open **Settings → Sources → Source repositories**.
2. Enter the link to the source repository you want to use and confirm.
3. Kawa loads the repository and reports how many sources it contains.
4. Go back to the home screen. Your configured sources are ready to use.

You can refresh or remove repositories in the same screen. Under **Settings → Sources** you
can enable or disable individual sources for search.

If you are creating or sharing a source repository yourself, the file format is documented in
[SOURCE_REPOS.md](SOURCE_REPOS.md).

## Legal and responsibility

Kawa is a personal research and hobby project. It is not a commercial product and is not sold
or distributed anywhere else. This repository is the only official source for Kawa, and the
project is provided here as-is, for learning and experimentation.

Kawa is a media browser and player only. It does not include, host, provide or distribute any
media, catalogs, sources or links. Kawa is not affiliated with, endorsed by or connected to
any website, service or source that you choose to add.

**Do not use Kawa for anything illegal.** You are solely responsible for the source
repositories you add and for how you use them. You must only add and use sources that you are
legally allowed to access and use in your jurisdiction. The developer of Kawa has no control
over and takes no responsibility for any third-party repositories or for the content
available through them.

## For developers

Kawa is written in Kotlin with Jetpack Compose and Media3/ExoPlayer. Minimum Android version is
7.0 (`minSdk 24`).

Build a debug APK (Android SDK and a JDK required):

```sh
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Source repositories are plain JSON files loaded at runtime. The format is documented in
[SOURCE_REPOS.md](SOURCE_REPOS.md).

## Third-party software and attributions

Kawa's third-party asset attributions, dependency sources and applicable license texts are
listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

# Jetsam for Android TV

A native Android TV client for a self-hosted Jetsam instance, built with Kotlin, Compose for TV, and AndroidX Media3.

## Features

- Android TV / Google TV launcher support and remote-first navigation
- Home catalogue, Movies, TV, Anime, and search
- Item details and named source selection
- HLS playback through Media3 ExoPlayer
- Account sign-in and two-factor verification
- Kids Mode preference
- Stream heartbeat and session cleanup
- HTTPS-only configurable API endpoint (default: https://jetsam.of.to)

Only index, access, or distribute media you own or are authorized to use. Follow applicable law and the terms of the services you configure.

## Build

Requirements: JDK 17, Android SDK platform 36, and Gradle 8.14.3.

Run:

    gradle --no-daemon :app:assembleDebug

The debug APK is written to app/build/outputs/apk/debug/app-debug.apk. GitHub releases attach this debug-signed development APK for sideloading. It is not a Play Store production build; production distribution requires a private release keystore and a separately configured signing workflow.

## Installation

Download the APK from a GitHub release and install it on an Android TV device using the device's supported developer installation workflow. The app declares the Leanback launcher category and does not require a touchscreen.

## Backend

The client uses the existing Jetsam API: catalogue home/browse/search, item details, login and two-factor verification, Kids Mode, stream creation, heartbeat, and stream cleanup. It uses the server-issued session cookie and stream token; it does not store account passwords.

## License

GPL-3.0-or-later.

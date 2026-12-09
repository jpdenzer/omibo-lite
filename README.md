# omibo-lite

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/images/pin-showing-photo.jpg" alt="Omibo pin displaying a photo sent from omibo-lite" width="240"></td>
    <td align="center" width="33%"><img src="docs/images/pin-pairing-screen.jpg" alt="Omibo pin waiting for a Bluetooth connection, advertising as YWYB_PJ_1B88" width="240"></td>
    <td align="center" width="33%"><img src="docs/images/pin-back-label.jpg" alt="Back of the Omibo pin showing model B-1.8YC-01 and FCC ID 2BUJX-B-18YC-01" width="240"></td>
  </tr>
  <tr>
    <td align="center"><sub>A photo sent with omibo-lite</sub></td>
    <td align="center"><sub>Pin waiting for a connection (<code>YWYB_PJ_…</code>)</sub></td>
    <td align="center"><sub>Model B-1.8YC-01: check the label on the back</sub></td>
  </tr>
</table>

A lightweight, open-source Android companion app for the **Omibo Smart Video Pin**
(model **B-1.8YC-01**: 1.8" round display, Bluetooth 5.0, USB-C).

The official app needs an account, a cloud connection and a long list of
permissions just to put a photo on a badge. omibo-lite does one thing: it
sends your photos, short videos, animated GIFs and QR codes to the pin.

- **No** accounts, ads, trackers, analytics or cloud services
- **No** `INTERNET` permission at all
- Only Bluetooth ("Nearby devices") permissions. Media comes through the
  Android Photo Picker, so no storage permission is needed.
- All cropping and transcoding happens on the phone

## Install

1. On your Android phone (Android 8.0 or newer), open the
   [**latest release**](https://github.com/jpdenzer/omibo-lite/releases/latest)
   and download `omibo-lite-v*.apk`.
2. Open the downloaded file. Android will ask you to allow installs from
   your browser or file manager: allow it, then tap **Install**.
3. Google Play Protect may warn about an unknown app. Choose **Install
   anyway**; that's expected for apps from outside the Play Store.
4. Open **Omibo Lite**, turn on your pin, tap **Scan** and allow
   **Nearby devices**.

> If the official Omibo app is connected to your pin, close it first. The
> pin accepts only one connection at a time.

**Verifying the download (optional):** release APKs are signed with this
certificate:

```
SHA-256: 5B:0E:E6:16:3B:3C:62:FB:A7:AF:99:1D:1F:CD:0A:36:A6:84:A9:7B:C4:C6:6B:35:83:45:D5:BF:DB:79:BD:F6
```

Check it with `apksigner verify --print-certs omibo-lite-v*.apk`.

## How it works

1. **Scan & connect.** Finds pins advertising as `YWYB_PJ…` over BLE.
2. **Pick** a photo, video or animated GIF with the system Photo Picker, or
   **make a QR code** from a link, with an optional short caption under it.
3. **Frame it.** Pinch and drag inside a circular preview that matches the
   round display.
4. **Send.** The media is converted to the pin's native format and streamed
   over BLE with an MD5 check at the end.

| Media | Sent as |
|---|---|
| Photo | 360×360 JPEG |
| Video | 360×360 Motion-JPEG AVI, 25 fps, ~3 Mbit/s, no audio; pick any clip of up to 10 s |
| Animated GIF | converted to the same AVI format, up to 60 s |
| QR code | generated on the phone, sized to fit the round display, sent as a photo |

The full protocol is documented in [`docs/PROTOCOL.md`](docs/PROTOCOL.md).

## Project layout

```
app/src/main/java/app/omibolite/
├── ble/     GATT client, scanner, Omibo protocol framing and upload session
├── media/   crop math, JPEG still pipeline, AVI/MJPEG writer, video and GIF transcoders,
│            a small pure-Kotlin GIF decoder, QR code rendering (ZXing)
├── ui/      Jetpack Compose (Material 3) screens and ViewModel
└── usb/     placeholder (the official app has no USB transfer path)
```

## Building

Requirements: JDK 17 and the Android SDK (platform 35).

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties   # if not already set
./gradlew assembleDebug        # → app/build/outputs/apk/debug/omibo-lite-<version>-test.<date>.<time>.apk
./gradlew testDebugUnitTest    # JVM unit tests: protocol, AVI writer, crop math, GIF decoder, QR codes
```

Install with `adb install app/build/outputs/apk/debug/omibo-lite-*-test.*.apk`.
Debug builds appear as **Omibo Lite Test** and use the package name
`app.omibolite.debug`, so they can sit alongside a release install. The version is
shown under the app title.

`./gradlew assembleRelease` makes an unsigned release APK unless a signing
properties file is available (see `app/build.gradle.kts`). The release key is
never stored in this repository.

- Min SDK 26 (Android 8.0)
- Target SDK 35 (Android 15)
- Kotlin, Jetpack Compose

## Status

**Working on real hardware.** Photo and video upload have been verified on a
Pixel 8 Pro (Android 17) with a B-1.8YC-01 pin.

Not yet tested:

- Android 8–11, which use a different (location-based) Bluetooth permission flow
- Other pin firmware versions
- Phones with less reliable Bluetooth stacks

Known limitations:

- Firmware updates are intentionally not supported.

**Reporting a problem:** please open an issue with your phone model, Android
version, and the app's debug log (**Show debug log → Copy** in the app).
Reports that it works on your phone are welcome too.

## Legal

omibo-lite is an independent project for interoperability with hardware you
own. It is not affiliated with or endorsed by the maker of Omibo. No
proprietary code or assets from the official app are included in this
repository. "Omibo" is used only to identify the compatible device.

Licensed under the [MIT License](LICENSE).

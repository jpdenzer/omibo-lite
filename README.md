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
sends your photos and short videos to the pin.

- **No** accounts, ads, trackers, analytics or cloud services
- **No** `INTERNET` permission at all
- Only Bluetooth ("Nearby devices") permissions. Media comes through the
  Android Photo Picker, so no storage permission is needed.
- All cropping and transcoding happens on the phone

## How it works

1. **Scan & connect.** Finds pins advertising as `YWYB_PJ…` over BLE.
2. **Pick** a photo or video with the system Photo Picker.
3. **Frame it.** Pinch and drag inside a circular preview that matches the
   round display.
4. **Send.** The media is converted to the pin's native format and streamed
   over BLE with an MD5 check at the end.

| Media | Sent as |
|---|---|
| Photo | 360×360 JPEG |
| Video | 360×360 Motion-JPEG AVI, 25 fps, ~3 Mbit/s, no audio, up to 10 s |

The full protocol is documented in [`docs/PROTOCOL.md`](docs/PROTOCOL.md).

## Project layout

```
app/src/main/java/app/omibolite/
├── ble/     GATT client, scanner, Omibo protocol framing and upload session
├── media/   crop math, JPEG still pipeline, AVI/MJPEG writer, video transcoder
├── ui/      Jetpack Compose (Material 3) screens and ViewModel
└── usb/     placeholder (the official app has no USB transfer path)
```

## Building

Requirements: JDK 17 and the Android SDK (platform 35).

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties   # if not already set
./gradlew assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # JVM unit tests for protocol, AVI writer and crop math
```

Install with `adb install app/build/outputs/apk/debug/app-debug.apk`.

- Min SDK 26 (Android 8.0)
- Target SDK 35 (Android 15)
- Kotlin, Jetpack Compose

## Status

**Early / untested on hardware.** The protocol was worked out by static
analysis of the official app. The app builds and its unit tests pass, but
transfers have not yet been checked against a real pin.

Known open questions (see `docs/PROTOCOL.md`):

- Does the pin's firmware accept a minimal AVI 1.0 file, or does it need
  FFmpeg's exact layout?
- Animated GIFs are treated as still images (first frame) for now.
- Firmware updates are intentionally not supported.

Bug reports with logs from a real pin are very welcome.

## Legal

omibo-lite is an independent project for interoperability with hardware you
own. It is not affiliated with or endorsed by the maker of Omibo. No
proprietary code or assets from the official app are included in this
repository. "Omibo" is used only to identify the compatible device.

Licensed under the [MIT License](LICENSE).

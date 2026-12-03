# Omibo Smart Video Pin — Protocol Notes

Clean-room description of how the official Omibo Android app (package
`fun.yuanwu.app`, a DCloud uni-app build) talks to the **Omibo B-1.8YC-01**
pin. These notes were written by observing the app's behaviour in a
decompiled build for interoperability purposes. No proprietary code is
reproduced here; everything below is a plain-language description of the
wire protocol and media format.

> Status: derived from static analysis only. Items marked **(unverified)**
> have not yet been confirmed against real hardware.

---

## 1. Discovery

| Item | Value |
|---|---|
| Transport | Bluetooth Low Energy (GATT) |
| Advertised local name | contains `YWYB_PJ` (substring match) |
| Scan filter | none by UUID; the app filters on the name in software |
| Scan timeout used by the app | 5 s |
| Connect timeout used by the app | 5 s (Android) |

The official app connects to the **first** device whose name contains
`YWYB_PJ`. A better client should list the matches and let the user pick one.

## 2. GATT layout

All UUIDs use the Bluetooth base UUID: `0000XXXX-0000-1000-8000-00805F9B34FB`.

| Short UUID | Role | Operations used |
|---|---|---|
| `ABCD` | **Primary service.** The app matches the service whose UUID contains `0000ABCD`. | — |
| `A001` | Session **challenge** | read |
| `A002` | Session **token** (challenge echo) | write |
| `A003` | **File header** (name + size); also returns the echoed filename | write, read |
| `DCBA` | **File data** stream, end marker, and final status | write, read |
| `A007` | **Control.** Unlink requests (app → pin) and cancel events (pin → app) | write (no response), read, notify |
| `A008` | **Header result** (accept or reject) | read |
| `A009` | **Hardware device ID** (raw bytes, the app shows them as uppercase hex) | read |
| `A004` | Firmware **version** | read |
| `A005`, `A006` | Firmware-update (OTA) channels | write (OTA only) |

### MTU

* The app requests an MTU of **512** right after service discovery (on Android).
* If that succeeds, the **chunk size is 507 bytes** (MTU minus a 5-byte
  margin). On iOS it also uses 507.
* A careful client should use `min(507, negotiatedMtu - 5)`. A chunk larger
  than ATT_MTU − 3 can never be sent.

### Encoding

Every text value (headers, status strings, markers) is plain **UTF-8**
with no terminator and no length prefix: one value per GATT write or read.

## 3. Session handshake

The pin uses a trivial challenge/echo "authentication". Before each file
transfer the app:

1. **Reads** `A001`. The pin returns an opaque challenge value.
2. **Writes** the exact same bytes, unchanged, to `A002`.

There is no key, no pairing/bonding requirement, and no cryptography. The
official app runs this handshake at the start of every upload, not once per
connection.

## 4. File upload

### 4.1 Header

3. Compute the **MD5** digest (16 raw bytes) of the whole file.
4. **Write** `"<filename>:<sizeInBytes>"` to `A003`, for example
   `image_abcde1733241234567.jpg:48211`.
   * The app retries up to 9 times if the write fails with a GATT-busy error.
5. After about **400 ms**, **read** `A008`. It returns one of:

   | Value | Meaning |
   |---|---|
   | `success` | header accepted; proceed |
   | `file_full` | the pin's file-count limit is reached |
   | `space_full` | not enough storage on the pin |

6. On `success`, **read** `A003` again. The pin returns the bare
   `<filename>`; the transfer goes ahead only if it matches what was sent.

### 4.2 Data

7. Enable **notifications on `A007`** and read it once. While the transfer
   runs, the pin may notify `file_cancel` (the user cancelled on the device).
   The sender must stop at once.
8. Split the file into chunks of the chunk size (§2) and **write** them to
   `DCBA` in order, one chunk per write.
   * The app uses the default (acknowledged) write type for data.
   * Pacing: on generic Android devices the app sleeps **10 ms after every
     40 chunks**. On Xiaomi/Redmi devices on Android ≤ 13 it sleeps 20 ms
     after every 40 chunks; on newer Xiaomi builds, 30 ms after every 7. On
     iOS, 30 ms after every 20.
   * A failed chunk write is retried with the same chunk.
   * There is **no per-chunk header, sequence number or checksum**: the
     stream is raw file bytes.

### 4.3 End marker & verification

9. **Write** the 21-byte end marker to `DCBA`:

   ```
   offset 0..4   ASCII "__END"   (5F 5F 45 4E 44)
   offset 5..20  MD5 digest of the whole file (16 bytes)
   ```

10. After about 200 ms, **read** `DCBA`. The pin returns:
    * `DONE`: the file was received and the MD5 matched. **Success.**
    * any other value (for example `FAIL`): the transfer failed.

### 4.4 Cancel (app → pin)

Write the ASCII string `__CANCEL` to `DCBA` at any point during the data
phase. The pin discards the partial file.

## 5. Unlink / disconnect

To disconnect cleanly, the app writes the ASCII string `_UNLINK_` to `A007`
(write-without-response), waits about **800 ms**, then closes the GATT
connection.

## 6. Media format

The pin has a **1.8" round display** that shows a **360×360** square frame.
The app crops the user's media to a square. It masks it as a circle only in
its own preview, so the transmitted file stays square and its corners are
simply not visible on the round screen.

### 6.1 Still images

| Property | Value |
|---|---|
| Container / codec | **JPEG** (baseline) |
| Resolution | **360 × 360** |
| Quality | maximum (the app asks the canvas for quality 1.0) |
| Filename pattern | `image_<5 random lowercase letters><unix-ms>.jpg` |

### 6.2 Video (and animated GIF)

The app transcodes video and GIF input with FFmpeg into:

| Property | Value |
|---|---|
| Container | **AVI** (RIFF) |
| Video codec | **Motion-JPEG** (`MJPG`), every frame a keyframe |
| Resolution | **360 × 360** (square crop, then scale) |
| Pixel format | `yuvj420p` (full-range 4:2:0 JPEG) |
| Frame rate | **25 fps** |
| Bitrate target | **3078 kbit/s** (about 15 KB per frame) |
| Audio | none |
| Maximum length | **10 s** for video, 60 s for GIF (enforced by the app) |
| Source size limit | 100 MB (enforced by the app) |
| Filename pattern | `video_<5 random lowercase letters><unix-ms>.avi` |

Equivalent FFmpeg invocation (for reference and testing):

```
ffmpeg -ss <start> -i <input> \
  -vf "crop=S:S:X:Y,scale=360:360:force_original_aspect_ratio=decrease,setpts=PTS-STARTPTS" \
  -c:v mjpeg -an -r 25 -b:v 3078k -pix_fmt yuvj420p -f avi out.avi
```

where `S` is the square side in source pixels and `X`,`Y` is the top-left
corner of the crop.

**(unverified)** Whether the pin's AVI parser needs FFmpeg's exact chunk
layout (`LIST odml`, `JUNK` padding, OpenDML super-index) or accepts a
minimal AVI 1.0 file (`hdrl`/`movi`/`idx1`). omibo-lite writes a minimal
AVI 1.0 file. If the pin rejects it, compare against an FFmpeg-made file.

The filename extension (`.jpg` / `.avi`) is probably how the pin picks the
decoder **(unverified)**.

## 7. Firmware update (not implemented by omibo-lite)

The official app downloads firmware from the vendor's cloud and streams it
over `A005`/`A006`, using a similar chunk/end-marker/`DONE` pattern. Its
version is readable on `A004`. omibo-lite does **not** implement OTA
updates: a faulty flash could brick the pin, and the images come from a
vendor server.

## 8. USB-C

The official app contains **no USB transfer logic**: no `UsbManager`, no
mass-storage or MTP handling. The USB-C port appears to be for charging
only. Whether the pin enumerates as a USB device on a PC is untested.

## 9. Things the official app does that omibo-lite does not

Accounts and login, cloud "AI" image generation, social feed, points and
recharge, analytics and event reporting, device "binding" to a cloud account
(it reads `A009` and uploads the hardware ID), and in-app APK updates.

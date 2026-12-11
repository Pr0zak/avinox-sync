# Avinox Ride — data access findings

Notes on getting ride and bike-status data out of the **Avinox Ride** Android
app (`com.avinox.ride`, v1.4.3, versionCode 6396) without routing through
Strava, from the owner's own bike and phone. This is an independent project,
not affiliated with or endorsed by DJI or Avinox.

Last updated: 2026-12-10.

Avinox Sync now gets rides only from the bike over Bluetooth (§3), with the
same file format as below. Reading Avinox Ride's files over the phone's own
adb was the first method; it was removed on 2026-12-10.

## Summary / decision

| Path | Gets | Effort | Risk | Status |
|------|------|--------|------|--------|
| Ride files (own app, built-in local adb) | Rides + end-of-ride battery/odometer | Low | Low | Used until 2026-12; removed |
| Ride files (Shizuku app) | Same | Low | Low | Replaced: needed a second app and a manual restart after each reboot |
| Ride files (wireless adb from another computer) | Same as above | Low | Low (flaky link) | Not used |
| Cloud API | Live status + full ride history | Medium | Medium (secret extraction, ToS, update-fragile) | Not used |
| **BLE direct to bike** | Rides off the bike + live status, no cloud | High | — | **Chosen** (the only source since app 0.10.0) |
| EU Data Act email | One-off full export (.txt/.csv/.db) | Trivial | None | Available on request |

The bike records each ride as a file and serves it over BLE; live status
comes over BLE too (§3). A ride file is complete only at ride end, so it
yields the ride and end-of-ride battery/odometer, not live status.

## 1. Ride files (the same format over BLE)

### Location (on-device)

```
/sdcard/Android/data/com.avinox.ride/files/ebike/data/<b-…_ov>/cloud_ride_rec_<SERIAL>_<N>.proto
```

- `<b-…_ov>` is a per-bike bucket directory (e.g. `b-0000000000000000000_ov`).
- `<SERIAL>` is the drive-unit serial (14 characters, e.g. `XXXXXXXXXXXXXX`).
- `<N>` is a monotonically increasing ride index (gaps appear when the app has
  evicted older cached rides — on this phone 1035–1041 were missing).
- Also present: `files/logs/*.log` (the app's own logs, **encrypted** — see §4),
  `files/analytics`, `files/sdk`.

Android ≥ 11 blocks ordinary apps (even with All-Files-Access) from reading
another app's `Android/data`; access needs adb/shell-level reach. Avinox Sync
used to get it through the phone's own wireless-debugging adb. It now
downloads the same files from the bike over BLE instead (§3).

### File format

251-byte header, then a sequence of frames. All little-endian.

Header:

| Offset | Type | Meaning |
|--------|------|---------|
| 0x00 | u32 | Magic `0xA5A5A5A5` |
| 0x06 | u32 | Ride id |
| 0x0A | u32 | Start epoch (s) |
| 0x0E | u32 | End epoch (s) |
| 0x16 | f32 | Total ascent (m) |
| 0x1A | f32 | Total descent (m) |
| 0x6E (110) | 18 bytes | Serial (NUL-padded ASCII) |

Frames (from byte 251 to EOF):

| Offset | Type | Meaning |
|--------|------|---------|
| +0 | u16 | Frame type — must be `0x02EB` |
| +2 | u16 | Payload length `L` |
| +4 | L bytes | Protobuf-encoded sample |

Walk to EOF rather than trusting any header sample count (some files carry one
extra trailing frame). ~1 sample/second.

### Sample protobuf field map

Field numbers were recovered by the community by cross-referencing against
Strava FIT exports (see §6). Not official. Scale = divide raw by the divisor.
A missing field is null, not 0 (a 0 altitude would invent a sea-level drop).

| Field | Channel | Scale |
|-------|---------|-------|
| 7 | speed | /100 (→ km/h) |
| 8 | assist level | — |
| 9 | cadence | /100 |
| 10 | motor torque | /100 |
| 11 | rider torque | /100 |
| 12 | total torque | /100 |
| 13 | rider power | /100 (W) |
| 14 | motor power | /100 (W) |
| 15 | total power | /100 (W) |
| 22 | gear | — |
| 23 | distance | /1000 (→ km) |
| 31 | latitude | IEEE-754 f64 bit pattern |
| 32 | longitude | IEEE-754 f64 bit pattern |
| 36/37/38 | IMU x/y/z | f32 bit pattern |
| 39 | altitude | /100 (m), signed |
| 40 | gradient | /100 (%), signed |
| 41 | temperature | /100 (°C); sentinel -99900 = none |
| 42 | pressure | /100 |
| 51 | heart rate | — |
| 52 | rider energy | /1000 (kJ) |
| 71 | battery | % |
| 72 | timestamp | epoch s |
| 73 | odometer | /1000 (→ km) |
| 75 | event | enum |

Protobuf wire types seen: 0 (varint), 1 (fixed64), 5 (fixed32), 2
(length-delimited). GPS doubles arrive as fixed64/varint bit patterns far above
2^53 — keep them as 64-bit integers and reinterpret as f64, do not go through a
JS Number.

### Verification

All 36 ride files on the phone parse without error. Odometer rises
monotonically across files (1033 → 521 km … 1075 → 1321.6 km), which is a good
cross-check that field 73 and its scale are correct. Date range 2026-02-18 →
2026-10-12.

## 2. Cloud API (not used)

The app talks to an Avinox cloud API. Every request carries a per-user token
and a request signature whose key is inside the app. Using it would mean
extracting that key, which is fragile across app updates and against the
vendor's terms, so this project does not use the cloud API. One data point
from the app's own status screen: the cloud keeps a recent location and
battery level for the bike.

## 3. BLE direct to bike (built)

App uses `flutter_blue_plus`. GATT UUIDs found in `libapp.so`:

- Vendor service `0000FFF0-0000-1000-8000-00805F9B34FB` with characteristics
  `FFF3` (notify), `FFF4` (notify), `FFF5` (write).
- DJI service `258EAFA5-E914-47DA-95CA-C5AB0DC85B11` (in `libdjibase.so`).
- Standard `1801` (GATT), `2A05`, `2902` CCCD.

Pairing: the app strings show a confirm-on-display flow ("Tap Pair on bike
control display", `BOND_BONDING`, `MtuSizeRequest/Response`,
`DeviceBondStateResponse`). The app also carries **NIST P-256** constants (the
curve `a = p-3` parameter `…fffffffc` and the group order
`…bce6faada7179e84f3b9cac2fc632551`), which first suggested an ECDH/ECDSA
handshake with session-encrypted FFF0 payloads. Capture 1 below disproved
that: the traffic is plain DJI DUML over the bonded link. A forum user ("Soarcer")
was reported to be sniffing phone↔bike BLE, but nothing was published.

### Capture 1 — 2026-10-14 — readable, not encrypted

Captured ~6 minutes of Avinox Ride ↔ bike traffic with Android's Bluetooth
HCI snoop log (method and tools: `research/ble/`). Result: **the app-level
traffic is plain DJI DUML**, not encrypted. The bike is bonded and the BLE
link is encrypted at the link layer, but the snoop log records above that.
No ECDH/key exchange appeared on connect (the bond already existed).

- Transport: one notify handle (`0x0012`, bike→phone) and one write-without-
  response handle (`0x0010`, phone→bike) on this bond; the app used a cached
  GATT table, so the capture has no discovery to map them to FFF3/FFF4 by
  UUID. 14,192 frames, **all with valid DUML CRC8/CRC16** (`research/ble/duml.py`).
- DUML v1 framing: `55 | len(10b)+ver | crc8 | src | dst | seq(le16) |
  type | cmd_set | cmd_id | payload | crc16`, crc8 init `0x77`, crc16 init
  `0x3692`. Phone is `0x02`; the bike's main unit `0x05`; also `0x27`, `0x0b`,
  `0x03`. Almost everything is cmd_set `0x57` (e-bike).
- The app polls: phone→bike `57/90` and `57/07` (1-byte requests, ~10/s);
  bike answers `57/90` (5/9/17/20/74 bytes), `57/07` (4/7/14/55 bytes),
  `57/81`, `21/06`, and pushes `57/09` (66 bytes) about once a second.
- **`57/09` = live status.** byte 0 = **battery %** (70 at connect, 69 after
  riding, 70 again while charging — the app showed 69 %); byte 1 = **charging**
  (0 → 1 at 15:59:37, when the charger went in). Bytes 2–17 carry two little-
  endian doubles, longitude then latitude: the bike's **GPS position** (−361.0 until set) —
  private, never commit sample payloads.
- **Capture 2 (2026-10-14 16:18–16:25, 29 timed marks)**
  confirmed more of `57/09`:
  - byte **57 = assist mode**: 0 Off, 1 Eco, 2 Trail, 3 Turbo, 4 Auto, 5 Boost
    (every mode tap matched within ~1 s; capture 2's "Boost" marks were the
    same mode, value 3 — capture 3 confirmed it as Turbo). In the ride files,
    level numbers are 0 Off, 1 Eco, 2 Trail, 3 Turbo, 4 Auto, and level 5 is Boost.
  - byte **14 bit 0 = HR assist** on/off (0x37/0x36); `57/23` (11 bytes)
    byte 4 also pushes 1/0 on each change.
  - **float32 LE at bytes 47 and 51**: ~28.3 slowly falling and ~25.4 —
    two temperatures in °C, shown by Avinox Sync as drive unit and battery.
  - Shifting and pedalling on the stand changed nothing — no ride was
    recording in the app, consistent with live telemetry only during one.
- **Capture 3 (16:34–16:38, 31 marks)**: modes as above;
  shifting, pedalling, braking, Boost and Walk assist changed nothing; no
  new message types appeared. No ride was actually recorded (no new
  `cloud_ride_rec_*.proto` on the phone), so "live telemetry only during a
  recording" is still untested. Note the ride files on the phone carry
  times well after the ride (rides of Oct 12 written Oct 13 18:46), so the
  bike may record rides itself and the app download them afterwards —
  in which case speed/power/gear may never stream live over BLE.
- **Ride download (2026-10-14 16:45) — rides come off the bike over BLE.**
  The bike records rides itself; the app's manual "download" pulls them as
  files. Reassembled from the capture, `ride_rec_1077.proto` (6,161 B) and
  `ride_rec_1076.proto` (168,859 B) are **byte-identical** to the
  `cloud_ride_rec_*` files the app saved. Sequence seen:
  - `57/13` (phone `00`) → bike: u32 1000, u32 1077 — the stored ride range.
  - `57/14` (phone `00 <u32 ride>`) → 130-byte ride summary; `01 <u32 ride>`
    selects it for download.
  - `00/2a` phone → bike `08 07 "/sdcard" 09 01 <n>` opens the transfer;
    bike `00/2a` (cmd_type 0x20) `01 <u32 size> <u8 len> <name> …` then data
    chunks `04 <u32 index> <256 bytes>`; phone acks with cmd_type 0xC0
    (`00 <u32 …>`).
  - Each connect the app also writes `00/4a` (clock), `07/45` (39 bytes:
    an account ID and the owner's **account e-mail in ASCII** — private,
    never commit captures).
  Consequence: a client that sends these read requests could download rides
  with no Avinox Ride involvement. On the same phone it can reuse the
  existing bond (bonds are per device, not per app).
- **Own client works (2026-10-14, Avinox Sync 0.5.0 debug):** with Avinox
  Ride closed, `BikeBle` connected over the existing bond, read the GATT
  table — service FFF0 = **FFF5** handle 0x10 write/write-no-response (the
  phone→bike channel), **FFF4** 0x12 notify (bike→phone), **FFF3** 0x15
  notify (unused so far) — enabled FFF4, and got replies to `57/13`
  (rides 1000…1077) and `57/14 00 <1077>` (start/end u32 unix at bytes 1/5)
  within ~0.3 s, with no handshake first.
- **Power (2026-10-14 17:21–17:22, app power buttons).** With the bike
  switched off, its Bluetooth part still accepts the connection and address
  `0x27` keeps sending `57/01 [02]` once a second, but the drive unit `0x05`
  answers nothing. After the app's power-on, `0x05` starts answering ~5 s
  later (17:21:09).
  - **`57/80 [22 01 01]` → `0x05` = power off** — confirmed: sent when the
    owner tapped power off (17:22:02); `0x05` went silent 5 s later.
  - **Power on — confirmed with Avinox Sync's own button (17:39–17:45):**
    1. `57/0a [00]` → `0x27` wakes the drive unit's communication; `0x05`
       answers ~5 s later (the bike is not switched on yet);
    2. `57/80 [22 01 00]` → `0x05` (reply `00`) switches the bike on.
    The Avinox Ride app sends the same two, 9 s apart, after connecting.
  - Never sent by Avinox Sync without a deliberate user action.
- `00/4f` (233/265 bytes, 4×) and `00/01` (30 bytes) also contain 69 at fixed
  offsets — likely a full status/info dump.
- `57/90` pages (`00`…`13`, phone asks by page byte) and most `57/07`
  sub-pages are **static settings** read on connect — `57/90` pages
  `03 04 05 06 10` (74 bytes) look like per-assist-mode support curves.
- `57/07` sub `32` (to `0x05`): a u16 at bytes 3–4 moved 738 → 740 → 739
  around charging — unidentified (pack voltage? energy?).
- `57/06` **writes a setting**: phone → `0x0b` `26 01 50` at 15:59:46 and
  `26 01 46` at 16:02:07; `57/07` sub `26` then reads 0x50 (80) / 0x46 (70).
  **Confirmed by the owner: this is the max charge limit** (set to 70 % in
  the Avinox Ride app). Read: `57/07 [26]` → `0x0b` answers
  `[00 26 01 <percent>]`. Write: `57/06 [26 01 <percent>]` → `0x0b`.
  Avinox Sync reads and sets it (70/80/95/100 %, the app's choices);
  setting 80 % from Avinox Sync was confirmed by read-back and the bike
  started charging (2026-10-14 18:12).
- More `57/09` fields from plugging in (2026-10-14 18:11): byte **61** =
  charger connected (3 plugged, 0 unplugged); **u16 at 58–59** ≈ 560–634
  while charging, 0 otherwise — likely charging power in W (DJI's Avinox
  charger is ~600 W), unconfirmed. Byte 56 is a noisy analog value
  (48–68) that rose around a Boost; unidentified.
- `00/4a` = phone sets the bike's clock (UTC y/m/d/h/m), `00/01` = version
  info (ASCII), `07/45` phone → bike (39 bytes: account ID and e-mail, above),
  `57/23` = bike event push (two at 15:57:28/33, one byte 00 → 01),
  `21/06` = 1 Hz heartbeat counter.
- **Not in capture 1: speed, cadence, rider/motor power, assist level,
  gear, temperatures, odometer.** (Assist level and the temperatures were
  later found in `57/09`, above; the rest comes in the ride files.) Pedalling, shifting and assist changes on
  the stand produced no streaming data — the app was not recording a ride,
  and the bike seems to stream live telemetry only during one (the app writes
  the ride `.proto` with exactly these fields). Capture 2: start a ride in
  Avinox Ride, then single timed changes.

Answered by the app: a second app on the same phone reuses Avinox Ride's
bond and needs no handshake (above). Avinox Sync stays away while Avinox Ride
is in use, since both share the link. A reader on another device (Pi /
ESP32) would need its own bond through "Tap Pair on bike control display";
that is untested.


Note: the bike is also ANT+ certified, but owners report it does **not**
broadcast an eBike profile to Garmin head units; ANT+ appears to be for
receiving sensors (e.g. HR straps) into the display.

## 4. App logs — encrypted

`files/logs/*.log` (up to ~200 MB each) are not plaintext; sampled content is
high-entropy base64-looking blocks, no readable URLs or JSON. The decompiled
app references AES/HMAC. Not worth pursuing — the ride files already carry the
useful telemetry.

## 5. Dead ends / non-options

- **Manual export:** the app has no GPX/FIT/TCX file export in the UI; it only
  syncs to Strava/Komoot. (It does contain a TCX `TrainingCenterDatabase`
  schema string, but no user-facing export was found.)
- **Third-party apps:** none read Avinox directly; they only receive a ride
  after Avinox pushes it to Strava/Komoot.
- **Emulator:** app won't run — APKPure's build is 32-bit-ARM only
  (`INSTALL_FAILED_NO_MATCHING_ABIS` on x86_64), plus a Play licence check
  (`com.pairip.licensecheck`) and no Bluetooth in the emulator.
- **USB adb:** not used.
- **EU Data Act:** email support@avinox-ebike.com for a one-off export as
  `.txt`/`.csv`/`.db`. Good for seeding full history, not for a live feed.
  Ref: https://www.avinox-ebike.com/terms/eu-data-act

## 6. Prior art

- `lucad87/avinox-setup-app` (GitHub, MIT) — the client-side `.proto` parser
  this work builds on (`public/avinox-proto-parser.js`), plus the `adb pull`
  recipe for the data dir that the first version used. Credits an "Avinox Ride Explorer" community RE effort
  for the field numbers.
- eMTB forums threads on export limits and a BLE-sniffing mention.

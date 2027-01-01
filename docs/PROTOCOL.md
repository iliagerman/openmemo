# MemoMind One Bluetooth protocol (as used by OpenMemo)

A reference for developers who want to talk to the glasses. These are the commands OpenMemo
implements in [`MemoProtocol.kt`](../app/src/main/java/com/openmemo/glasses/protocol/MemoProtocol.kt)
and [`TlvCodec.kt`](../app/src/main/java/com/openmemo/glasses/protocol/TlvCodec.kt). Everything marked
**verified** was tested on real glasses. The rest matches the official app's behaviour but has not
been exercised end to end.

## Transport

- Bluetooth Classic **SPP (RFCOMM)**, UUID `00001101-0000-1000-8000-00805F9B34FB`.
- The glasses accept one SPP client at a time. **Close the official MemoMind app** or it keeps the channel.
- The glasses are also a normal Bluetooth headset (A2DP + HFP): phone audio plays in the glasses, and the
  glasses mic is available as a Bluetooth (SCO) mic.

### Frame

```
[0]        header     0xFA for the first/only chunk, then 0x01..0xEF cycling
[1..3]     length     uint24 big-endian = body bytes + 9
[4]        eventId    sequence number; the reply carries the same eventId
[5]        serviceId
[6]        commandId
[7..N-3]   body       TLV fields (max 642 bytes per chunk; larger packages are split)
[N-2..N-1] checksum   uint16 big-endian = sum of bytes [0..N-3] & 0xFFFF
```

### TLV field

```
[0]     type    1 Bytes, 2 String (UTF-8), 3 Int32, 4 Timestamp, 5 JSON, 6 Status, 7 Int16, 8 Int8
[1..3]  length  uint24 big-endian
[4..]   value
```

Most commands are acknowledged with a reply on the same service/command/eventId carrying one
`Status` TLV (`0` = OK).

## Services

| Id | Service |
|---|---|
| `0x01` | System / device settings |
| `0x02` | Dashboard (clock, calendar, to-do) |
| `0x03` | Live text (subtitle-style view, adds lines) |
| `0x04` | Teleprompter (8 rows x 36 chars, redrawn in place, fixed focus box on rows 3–5) |
| `0x05` | Notifications |
| `0x06` | Navigation |
| `0x09` | Second device |
| `0x0C` | Voice AI (native assistant UI) |

## Commands

### System (`0x01`)

| Cmd | Payload | Meaning |
|---|---|---|
| `0x01` | – | Main-channel probe (send first after connecting) **verified** |
| `0x06` | No fields → String containing JSON | Read settings. `hd_feature` is a **string** containing three Quick Menu IDs, e.g. `"[1,4,3]"`. `bat`, `brt`, `autobrt`, `pos`, `dist` and `light_ut` report battery and display state. The reply also carries `lang`, the glasses' own menu language (see `0x08`), and `font`. Tested offline on stock 1.0.4.83. |
| `0x03` | Timestamp + Int8 + Int8 + Int8 1 + Int16 240 + String | Set the clock: local wall-clock time as Unix seconds (no time zone), 1 = 24-hour clock (read back as `tf`), 1 = day-first dates, then three fields the official app always sends the same (OpenMemo copies them, including its client string `android-V1.3.87`). Sent on connect and when a format changes. **HCI capture** on 1.0.4.127 |
| `0x08` | Int8 0..10 | Menu language: the position in the official app's language list, from 0 — Simplified Chinese, Traditional Chinese, English, Japanese, Korean, German, French, Spanish, Italian, Russian, Portuguese. **verified** by HCI capture of the official app on 1.0.4.127 (Spanish 7, English 2, German 5, each ACKed). The official app also sends it on every connect. |
| `0x0A` | Int8 0..8 | Image height |
| `0x0B` | Int8 0..8 | Image distance, 1.0 m + 0.5 m per step |
| `0x0E` | Int8 1..10 | Screen brightness |
| `0x0F` | Int8 0/1 | Auto brightness |
| `0x10` | Int8 0/1 | Wear detection |
| `0x2A` | Int8 0/1 | Eco mode, read back as `psm`. The official app follows it with the wake word (`0x38`): 0 when eco turns on; 1, then `0x2B` 0, when it turns off. **HCI capture** on 1.0.4.127 |
| `0x2B` | Int8 0..2 | Monocular display (offered in eco mode): 0 both sides, 1 right eye, 2 left eye (the official app's default). Read back as `sdm`. **HCI capture** on 1.0.4.127 |
| `0x2D` | Int8 0/1 + Bytes (glasses → phone) | Glasses put on (1) / taken off (0) |
| `0x32` | Int8 0/1 | Long recording ("Memo Memory") on/off **verified**; open the audio channel first |
| `0x3C` | Int8 0/1 (glasses → phone) | Long recording actually running **verified** |
| `0x92` | – | Empty the glasses' Notifications menu. The official app sends it after notifications off (`0x05 / 0x03` 0) **HCI capture** on 1.0.4.127, **verified** |
| `0x84` | Int8 0/1 | The Lyrics card's Dynamic Dashboard; sent only when the switch changes. No visible change seen on the glasses. Its Auto Fullscreen sends nothing **HCI capture** on 1.0.4.127 |
| `0x44` / `0x45` | Int (glasses → phone) / Int8 | Memo Memory switched on the glasses / reply 0 = done |
| `0x46` | String containing JSON + NUL | Start Pomodoro: `{"sid","work_s","rest_s","cycles","focus"}`; `sid` is any session id, lengths in seconds. `focus` 1 (the official app's Focus mode, on) gives the timer the screen with its tap, double-tap and hold controls; 0 runs it in the background, the glasses usable as normal and with no way to skip or end it from them. **HCI capture** on 1.0.4.127 (focus 1), **verified** on the glasses (both) |
| `0x47` | String containing JSON + NUL | End Pomodoro: `{"sid","op":0,"work_s","rest_s","cycles","focus"}` with the running session's values, after reading its status (`0x48`). The glasses answer `0x49` with `state` 0, `reason` 2. Other `op` values weren't seen. **HCI capture** on 1.0.4.127 |
| `0x48` | – / String containing JSON | Pomodoro status query; the reply has the same fields as `0x49` **verified** |
| `0x49` | String containing JSON (glasses → phone) | Pomodoro changed: `sid`, `state` (1 running), `phase` (1 focus, 2 rest), `remaining_s`, `cycle`, `cycles`, `work_s`, `rest_s`, `focus`, `reason` **verified** |
| `0x11` | JSON meta + Bytes per glyph | Upload 1-bpp font glyphs (how OpenMemo adds Hebrew) **verified** |
| `0x16` | Int8 5..20 | Seconds the screen stays on |
| `0x28` | – | Usage reporting, **not** device settings |
| `0x33` | Int8 0/1 | Wake on head-up |
| `0x34` | Int (glasses → phone) | A shortcuts-panel slot was picked; value = shortcut id |
| `0x37` | JSON `[left,middle,right]` | Shortcuts panel slots (shortcut ids) **verified (ACK)** |
| `0x6B` | Int8 0..4 | Quick Launch head movement sensitivity; the official app shows it as 1..5. Read back as `head_sens`. **HCI capture** on 1.0.4.127 |
| `0x65` / `0x66` | – / chunks | Request a screenshot of the lens framebuffer / LZ4 banded reply **verified** |
| `0x7B` | – / Int8 1 | Heartbeat; with Int8 1 enables the long-recording heartbeat **ACK verified** |

Shortcut ids, as the official app names them on 1.0.4.127 (**HCI capture** of its whole Quick Launch list): 0 Captions,
1 Recorder, 2 Teleprompter, 3 Translator, 4 Play/Pause, 5 Previous Track, 6 Next Track, 7 Volume+, 8 Volume−,
9 Mute Toggle, 10 Sound Toggle, 12 Brightness+, 13 Brightness−, 14 Shut Down, 15 Restart, 18 Memo Memory, 20 Pomodoro.
There is no "Ask AI" id: OpenMemo answers a picked 0 by asking the AI.

What a pick needs from the phone (**HCI capture** of the official app on 1.0.4.127, **verified** on the glasses):
Shut down (14) and Restart (15) send nothing; the glasses act alone. Sound toggle (10) sends `0x01 / 0x34` [10] and
the phone switches the sound with `0x01 / 0x23`: Int8 0 Harman, 1 Quiet mode ("private sound effects"). The glasses
report the mode as `eq_mode` in `0x01 / 0x06`. The official app answers about 300 ms after the pick; answered at once,
the glasses switch without showing their banner. Teleprompter (2) sends `0x01 / 0x34` [2] and the official
app opens its teleprompter (`0x04 / 0x01`); in its voice-follow mode a tap on the glasses sends `0x04 / 0x0A` [0]
(pause) or `0x04 / 0x0B` [0] (resume), which it echoes back without fields, and a long press closes it (`0x01 / 0x1D`
[5]). Memo Memory (18) sends no pick: the glasses ask `0x01 / 0x44` [1] and the official app answers `0x01 / 0x45`
[1] (rejected) without Memo+, which the glasses show as "Please upgrade to Memo+ membership". Pomodoro (20) sends `0x01 / 0x34` [20]; the
official app asks for the status (`0x01 / 0x48`) and then starts the timer with its own lengths (`0x01 / 0x46`). Its
Pomodoro page starts and ends a session the same way from the phone (`0x01 / 0x46`, `0x01 / 0x47`). The
glasses run the timer themselves (tap pauses, double tap skips a phase, a 2 s hold ends it) and report each change in
`0x01 / 0x49`.

### Dashboard (`0x02`)

| Cmd | Payload | Meaning |
|---|---|---|
| `0x01` / `0x02` | Int8 | Clock style. Both reach the stock style writer on 1.0.4.83. `0x02` is not timestamp sync. The official app sends `0x01` then `0x02` with the same id; its four styles, in order, are 4 (outline), 3 (bold, with card icons), 1 (analog) and 2 (segment) (**HCI capture** on 1.0.4.127). Not read back. |
| `0x03` | JSON `{"c","w","t","i","l","h"}` | The weather beside the clock: place, conditions, temperature, QWeather icon code (the official app ships QWeather's icon font; 305 is light rain), low and high, whole degrees. The glasses take no unit and print `t°`; for °F the official app converts the numbers itself. It sends this on a weather or unit change, and on connect inside `0x02` after the clock style id: Int8 style + the same JSON (**HCI capture** on 1.0.4.127, **verified** on the glasses) |
| `0x07` | Int8 wake card + JSON `[]` + JSON ordered IDs | Replace visible cards and select one independently of position. The firmware stores the order and selection separately. Tested offline against the stock handlers and launcher with simulated storage, not a physical reboot. |
| `0x08` | Int8 slot + JSON `[{"id","ti","ts","c"}]` | Card data by card id. Calendar events (≤ 15) go to the Calendar card under the id the dashboard lists it as, 11 or 10; `[]` there shows "No schedule for the coming week". Events sent as 10 while the dashboard lists 11 don't show (**verified** on the lens). For calendar events `ti` is the title, `ts` the time **as text** the glasses print under it (the official app sends `"13:51 – 14:51"`) and `c` the location (**HCI capture**). The glasses put the last event (or highest `id`) on top, so OpenMemo sends the week furthest-first with the next event numbered highest. Slot 2 + `[]` clears notifications **verified** |
| `0x0C` | Int8 card (glasses → phone) | The Home card in focus as the wearer moves through the cards. The official app answers by making that card the wake card (`0x07`); OpenMemo doesn't. |
| `0x10` / `0x11` | Int8 card + Int8 count (glasses → phone) / Int8 card + JSON | A card was opened on the glasses, which ask for its data (seen: 11 Calendar, 15); the answer is the card's list as `0x11`, in `0x08`'s format. Unanswered, the glasses say "Loading timed out". **HCI capture**, **verified** on the glasses |
| `0x08` | Int8 `9` + JSON `[{"id","ti","ts","c":"","do":0}]` | To-Do card: `ti` the task, `ts` its due date as text (the official app sends `"Dec 8 All Day"`, or `""` with none), `do` 0 for open. Opening the card asks for it with `0x10` [9, 15] and takes the same list as `0x11` (**HCI capture** on 1.0.4.127, **verified** on the glasses) |
| `0x12` / `0x13` | Int8 card + Int8 kind + JSON `{"id","status":1}` (glasses → phone) / the same, echoed | A to-do was ticked off on the glasses (seen: card 9, kind 2). The phone echoes the fields **unchanged**, the JSON's trailing NUL included, and the glasses answer status 0, strike the item through and drop it; the official app then sends `0x08` without it. Without the NUL the glasses answer status 3 "invalid dashboard tlv" and leave the item grey. **HCI capture**, **verified** on the glasses |
| `0x08` | Int8 `6` + JSON `[{"c","id","src","t"}]` + Int8 `1` | News card: headline, positive id, source, time; the official app sends ≤ 3 **ACK verified** |
| `0x10` / `0x11` | Int8 `6` + Int8 count (glasses → phone) / Int8 `6` + JSON items + Int8 `1` | The News card was opened on the glasses (seen: count 10); the answer has `0x08`'s items and trailing `1`, up to the count. The official app sends its podcast items oldest first, the newest last with id 1, `c` the title and the start of the description, `src` the item's address and `t` milliseconds as text. **HCI capture** on 1.0.4.127 |
| `0x12` / `0x13` | Int8 `6` + Int8 `1` + JSON `{"id"}` (glasses → phone) / Int8 `6` + Int8 `1` + JSON `{"id","detail"}` + NUL | A News item was opened on the glasses, with no `status`; the phone answers with the item's text (the official app sent a podcast episode's description, about 480 characters), and the glasses ACK it. Its news categories send nothing. **HCI capture** on 1.0.4.127 |

The editor offers Notifications (2), Calendar (11), Stocks (4), News (6), Idea Notes (8), Media/lyrics (12) and To-Do (9). Calendar has two forms: 11 Detailed and 10 Compact. The official app's display preference puts one or the other in the list and sends the events under it (**HCI capture** on 1.0.4.127, **verified** on the lens); OpenMemo offers the same choice, Detailed by default. Example: `11`, `[]`, `[6,11,4,2]` selects Calendar with News first. Card 14 (`cstyle_shortcut`) after the cards is the function menu's entry; the official app's "Show function menu entry" adds or drops it, and it doesn't count toward the four cards (**HCI capture** on 1.0.4.127). `01/06` does **not** report the dashboard list, so OpenMemo keeps its own copy and sends it whole on each change, as the official app does; it doesn't send it on reconnect. A dashboard ACK confirms receipt only. Quick Menu readback confirms the three reported IDs, not that every ID resolves to a native action.

The Media/lyrics card (12) gets nothing over this protocol: the glasses fill it from standard Bluetooth AVRCP, which
Android answers for the phone's current media button session, whatever app that is (**HCI capture** of the official
app playing in VLC on 1.0.4.127: no phone-to-glasses message for the card, only AVRCP `GetElementAttributes` replies
with title, artist and album; **verified** on the lens with OpenMemo's podcast player and read aloud). The card shows
the title as a heading, the artist, and progress; each later title appears under it like the next lyric line, which
is how Salt Player's lyrics show (it puts the current line in the title and "artist - song" in the artist). A title
is cut at 63 characters (**verified**). Android picks the session of the app that is making the sound, so audio
played by a text-to-speech engine's own app doesn't count for the app that asked for it.

The Android unit tests share a packet and stock status fixture with an optional offline check. With the local 1.0.4.83 inspection folder and its `music-profile` Unicorn scripts, run `python tools/verify-native-settings.py /path/to/inspection-1.0.4.83` from the project root. This runs the packet through the original settings handlers and compares the launcher's restored order and selection. It does not use a Bluetooth radio.

### Live text (`0x03`)

`0x01` open (header string) · `0x04` add lines · `0x02` close · `0x13` JSON `{brt,pos,dist}` display settings.
Every `0x04` adds lines under the previous ones, so it suits subtitles, not pages.

### Teleprompter (`0x04`)

| Cmd | Payload | Meaning |
|---|---|---|
| `0x01` | JSON `[font, spacing, mode, speed, brightness, position, timer, 2]` | Open **verified** |
| `0x05` | Int8 page + JSON `["row1\nrow2\n..."]` | Show a page (replaces the screen) **verified** |
| `0x0B` / `0x0A` | – | Resume (hides "Tap to start") / pause **verified** |
| `0x02` | – | Close **verified** |

### Notifications (`0x05`)

`0x01`: Int8 style + JSON `{"id","a","type","ts","c","ti","pkg_name","nd"}`, which adds a notification **verified**.
The official app sends style 1 for Full Text and 3 for Icon (only the app's icon while the screen is off), `type` 0
for an app notification, and `nd` 1 while the phone is unlocked with its screen on, which the glasses save to their
list without popping up (its "Avoid duplicate alerts"; the switch itself sends nothing) (**HCI capture** on 1.0.4.127).
When its style changes the official app sends a sample in the new style: `type` 1, `id` 0, `a` "Preview Title",
`c` "Preview Content", no `ti` or `pkg_name`. The style applies to new notifications; the glasses' list keeps
the old ones as they were (**HCI capture**, **verified** on the glasses). Its notification filters (SMS, app
notifications, each app) send nothing.

`0x03`: Int8 1 or 0, whether the phone forwards notifications. The official app sends it on connect and when its
Notifications switch changes. Without 1 the glasses show a notification as it arrives but their Notifications menu
keeps nothing (**HCI capture**, **verified** on the glasses). Turned off, the official app follows with `0x01 / 0x92`,
which empties the menu; the glasses then say "Please enable message notifications" (**verified**).

The Notifications menu's Auto Clear is `0x01 / 0x93`: Int8 minutes after the menu is opened before the glasses clear
what it showed; the official app offers 5, 10, 15 and 0 for None (**HCI capture**).
There is **no per-notification delete**. Sending this command with only an `id` creates an empty
entry dated 1970. Clear everything with `0x02 / 0x08` (slot 2, `[]`).

### Navigation (`0x06`)

| Cmd | Payload | Meaning |
|---|---|---|
| `0x01` | JSON `[0,1,216,0,168,102,0,176,600,160,1]` (constant) | Open the navigation screen **verified** |
| `0x03` | Bytes | Overview image 600x160 |
| `0x04` | Bytes | Small image 168x102 |
| `0x06` | JSON `{"id","dtn","sch","rd","et","rc","ik","type"}` | Turn-by-turn state **verified** |
| `0x02` | – | Close |

- **Images:** 4-bit grey from the green channel, 2 pixels per byte with the first pixel in the high nibble, then a raw LZ4 block. The screen shows "Map is loading…" until both images arrive.
- **`id` (maneuver icon):** 1 straight, 2 left, 6 slight left, 15 right, 19 slight right, 28 keep left, 30 keep right, 32 U-turn, 46 arrive, 55 ferry.
- **`rc`:** the screen prints it as "Enter `rc`", so send a road name.

### Second device (`0x09`)

| Cmd | Payload | Meaning |
|---|---|---|
| `0x01` | Int8 1/0 | Allow a second connected device (audio) **ACK verified** |
| `0x02` | – | Query; reply Int8 1/0 **verified** |
| `0x03` | – | Query; reply JSON `[{"mac","n","sta","cod"}]` (name, `sta` 1 = connected) **verified** |
| `0x06` | String mac | Forget that device |

### Voice AI (`0x0C`)

`0x20` (glasses → phone): temple long-press. `0x21` open, `0x26` show prompt, `0x27` show answer, `0x28` close.

Verified on MemoMind One: a long-press opens the glasses' own view ("I'm listening, please speak.") and it keeps
their microphone, so the Bluetooth headset mic gives silence until `0x28` closes it (`0x2A [0]` follows the close).
That view ignores text sent with `0x26`/`0x27`.

## Audio channel (long recording)

A second RFCOMM socket, UUID `00002024-0000-1000-8000-00805F9B34FB`, carries the glasses' own recording
(`bluetooth/RecordChannel.kt`, details in [LONG_RECORDING.md](LONG_RECORDING.md)). **Verified on MemoMind One:**

- Open this socket **before** `0x01/0x7B [1]` and `0x01/0x32 [1]`; otherwise the glasses ACK but don't record.
- Packets: `0x52`, type (`0x91` = long recording, `0x01` = keep-alive every 10 s), 12-byte header with the
  frame count at byte 6, then up to 8 frames of 49 bytes: a 9-byte prefix (byte 4 = 40) and 40 bytes of Opus.
- Opus TOC `0xB8`: CELT, 16 kHz, mono, 20 ms frames (decodes cleanly with ffmpeg / Android).
- Audio arrives in batches, not live; the rest comes right after `0x32 [0]`. The glasses only record while worn.

## Stored recordings (service `0x0E`, channel `0x2026`)

Recordings the glasses kept in their own memory (Memo Memory while the phone was away, calls). Verified:
`0E/30` (glasses → phone, every ~6 s) announces a file [type, start, end, size, offset, ?];
`0E/31 [Int8 1, Int8 1]` starts the transfer on RFCOMM `00002026-…`; `0E/32 [0]` ends it and frees the
space. Packets: `52 32`, u16 BE body length, byte 6 frame count, bytes 7..10 Unix seconds (BE), frames of
`[u16 LE length][Opus]`. Details in [OFFLINE_AND_CALLS.md](OFFLINE_AND_CALLS.md).

## Tools

- `GlassesScreenshotManager` grabs exactly what the lens shows. In debug builds:
  `adb shell am broadcast -a com.openmemo.glasses.ACTION_SNAP_GLASSES` saves it to
  `/sdcard/Android/data/com.openmemo.glasses/files/screenshots/glasses_latest.png`.
- Logcat tag `OpenMemoProto` prints every TX/RX frame in hex.

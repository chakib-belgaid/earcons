<img src="docs/icon.png" width="96" alt="Earcons icon: three beamed notes with coral, amber and teal heads">

# Earcons

**A different notification sound for each kind of app on Android. No root needed.**

Messages chirp up, work knocks on wood, money rings a small bell, travel steps down three notes. After a day
you know what kind of app wants you before you look at the phone.

<p>
  <img src="docs/screenshot-light.png" width="300" alt="Earcons screen in light mode: setup status, then the list of sounds">
  &nbsp;
  <img src="docs/screenshot-dark.png" width="300" alt="Earcons screen in dark mode, scrolled down: the recent list, the learning log switch and the README link">
</p>

## How it works

Android lets each app choose its own notification sound, and an unrooted phone gives no way to change
another app's sounds (WhatsApp and Telegram even make a new sound setting for every chat). Earcons works
around that:

1. Your phone's default notification sound becomes `Earcons_silent`, 50 ms of silence. Every app that uses
   the default sound goes quiet. Apps that picked their own sound keep it.
2. Earcons listens for notifications. Whenever the phone would have played the default sound, Earcons plays
   the sound for that app's category instead. It follows the phone's own rules for when to stay quiet:
   Do Not Disturb, silent and vibrate mode, calls, silent or low-priority notifications, updates that should
   only alert once, a connected car or watch, and at most one sound per app per second.

The app on the phone shows whether everything is set up (with a button to fix what isn't), plays each
sound so you can learn them, and lists the last six notifications that made a sound (or would have),
with the sound each one got or why it stayed quiet.

**Nothing OS:** setting the default sound to "None" is not enough there. Nothing's generative notification
sounds take over every app that uses the default. `./device.sh enable` turns them off.

## Sounds

| Category | Sound | Apps in the default list |
|---|---|---|
| Messages | marimba, two notes going up | WhatsApp, Telegram, Signal, Messenger, Discord, Google and Samsung Messages, Phone, Meet, Instagram DMs |
| Work | woodblock knock-knock | Gmail, Outlook, Teams, Slack, Calendar, LinkedIn, GitHub, Zoom, Drive, Notion |
| AI | quick four-note sparkle | Claude, ChatGPT, Gemini, NotebookLM, Perplexity, Copilot |
| Money | small bell, twice | Revolut, PayPal, Google Wallet, Wise, N26 |
| Travel | vibraphone, three notes going down | Maps, Waze, Citymapper, Uber, Booking.com, Airbnb, BlaBlaCar, FlixBus, Trainline |
| Life | one low bell | Amazon, Uber Eats, Deliveroo, Keep, Google Home, Find Hub, Fitbit, Digital Wellbeing |
| Fun | two bubbly pops | Instagram feed, X, TikTok, Reddit, YouTube, YouTube Music, Spotify, Netflix, Chess.com, Lichess, Steam, Play Games, and any game |
| Other | one soft pluck | every app not listed |

The list lives in [`assets/categories.json`](assets/categories.json). Apps that say they are a game go to
Fun even when they are not listed.

## Install

You need an Android 11+ phone with [wireless or USB debugging](https://developer.android.com/tools/adb) on,
and on your computer:

- `adb`, `zip`, and JDK 17 with `javac` and `keytool` on your `PATH`
- the Android SDK with platform `android-36` and build-tools `36.0.0` (Android Studio's SDK Manager
  installs both); `build.sh` finds it through `ANDROID_HOME`, or at `~/Library/Android/sdk` when that is unset

No Gradle.

```bash
git clone https://github.com/chakib-belgaid/earcons && cd earcons
```

```bash
./build.sh
```

```bash
./device.sh install
```

```bash
./device.sh enable
```

`enable` grants Earcons notification access, sets the silent default sound (it remembers the old one for
`disable`) and, on Nothing OS, turns off generative notification sounds. Then open **Earcons** on the
phone: the card at the top should say *Earcons is on*. Tap each sound once to learn it.

## Make it yours

**Your own list and sounds.** Start from a copy of the default list:

```bash
mkdir -p local/tones && cp assets/categories.json local/categories.json
```

Edit `local/categories.json`. A tone in `local/tones/<category>.wav` (or `.ogg`) replaces the bundled one.
`local/` is git-ignored; `./build.sh` lays it over `assets/` (`NO_LOCAL=1 ./build.sh` builds the stock
defaults).

**Without rebuilding.** Push a config or tones to the phone; Earcons re-reads them on the next notification:

```bash
adb push local/categories.json /sdcard/Android/data/dev.chakib.earcons/files/categories.json
```

Tones go in `/sdcard/Android/data/dev.chakib.earcons/files/tones/<category>.wav` (or `.ogg`).

**Entries** in a category's list are a package name (`com.whatsapp`), a package and one of its notification
channels (`com.instagram.android/ig_direct`, which wins over the package alone), or a prefix
(`eu.kanade.tachiyomi.extension.*`). To find an app's package and channel, watch `./device.sh log` while
it notifies. Optional `descriptions` give each category the subtitle shown in the app. A new category
needs a tone with its name.

**Regenerate the sounds or the icon:**

```bash
uv run --with numpy python tools/make_tones.py
```

```bash
uv run --with pillow python tools/make_icon.py
```

## Commands

| Command | What it does |
|---|---|
| `./build.sh` | Builds `build/earcons.apk` with the bare SDK tools |
| `./device.sh install` | Installs or updates the app (keeps notification access) |
| `./device.sh enable` | Notification access, silent default sound, Nothing generative sounds off |
| `./device.sh play messages` | Plays one category's sound on the phone |
| `./device.sh log` | Live decisions: `<package> ch=<channel> cat=<category> -> PLAY` or `skip:<reason>` |
| `./device.sh status` | Shows the default sound and whether the listener is bound |
| `./device.sh log-on` / `log-off` | Turns the learning log on or off (same as the switch in the app) |
| `./device.sh pull-log` | Copies the learning log to `local/events.csv` |
| `./device.sh delete-log` | Deletes the learning log on the phone (same as the button in the app) |
| `./device.sh disable` | Puts back the previous default sound and revokes notification access |
| `./device.sh uninstall` | `disable`, then removes the app |

## Learning log

Off unless you turn it on, with the switch at the bottom of the app or `./device.sh log-on`. While it
is on, Earcons writes one line each time a notification that would make a sound arrives, and one each
time a notification leaves the shade, to a CSV on the phone:

```
time_ms,event,id,package,channel,category,decision,screen_on,reason
1765478400000,post,3fa91c02b7e4,com.whatsapp,chat 4,messages,play,0,
1765478520000,remove,3fa91c02b7e4,com.whatsapp,chat 4,,,,click
```

- `decision`: `play`, or why it stayed quiet (`dnd`, `ringer-vibrate`, ...).
- `reason`: how it left the shade: `click` (tapped), `cancel` (swiped), `cancel_all`, `snoozed`,
  `app_cancel` (the app removed it, often because you opened the app another way), `timeout`, ...
- `id`: a salted hash of the notification's key, so removals can be matched to arrivals without
  storing the key, which can contain contact ids.
- Never the title, the text or who it is from. A channel name can still say a lot on its own (some
  messaging apps make one channel per chat).

The file is `/sdcard/Android/data/dev.chakib.earcons/files/events.csv`. It is rotated at 10 MB, keeping one
older file. To look at it on a computer:

```bash
./device.sh pull-log                       # -> local/events.csv (git-ignored)
python3 tools/log_summary.py               # per app: tapped, handled in the app, swiped, snoozed, delays
python3 tools/log_summary.py --by channel --min 5
```

"Delete the log" in the app removes both files and picks a new salt.

The point is to learn, later, which notifications you act on quickly and which you ignore, so the
sound can say how much something matters to you as well as which app it came from. Nothing reads the
log yet.

## Privacy

Earcons has no internet permission. It reads which app sent a notification and how the system would
treat it (channel, importance, flags), never what the notification says. The recent list on its screen
keeps the last six entries in memory only and is gone when the app restarts. The learning log, when you
turn it on, stays on the phone until you pull or delete it (see above). It asks to see all installed
apps (`QUERY_ALL_PACKAGES`) to show app names and to recognise games.

## Limits

- If Android ever stops Earcons, notifications that use the default sound are silent (they still vibrate)
  until it reconnects. The app's status card shows this and has a Reconnect button.
- Changing the notification sound in Settings later undoes the silent default, so you hear both sounds.
  Run `./device.sh enable` again.
- Earcons may sound where the system would not: notifications an app marked silent through a hidden
  platform flag, while another app holds exclusive audio focus (an assistant listening), during an
  insistent notification, after unsnoozing, and for some repeat updates the system quietened in testing
  for reasons not found. Sounds that apps targeting Android 7 or older set per notification are not
  detected. Calls are detected through the audio mode, so a VoIP app that rings without changing it can
  still get a sound.
- Setup needs a computer once: `./device.sh enable` puts the silent sound file on the phone. Without it,
  the app's "Open sound settings" button has no `Earcons_silent` to pick.
- Not direct-boot aware: before the first unlock after a reboot, default-sound notifications are silent.
- Developed and tested on a Nothing Phone (3); Glyph light behaviour with the silent default was not checked.

## Development

CI runs on every push and pull request: `uvx ruff format --check tools`, `uvx ruff check tools`,
`python3 tools/check_config.py` (config, tones and descriptions), the log summary tests
(`python3 -m unittest discover -s tools`), and `./build.sh`, which compiles with
`javac -Xlint:all,-options -Werror`. Each run uploads the APK as an artifact. That APK is signed with a throwaway
key, so installing it over a locally built one needs `./device.sh uninstall` first.

## License

[MIT](LICENSE)

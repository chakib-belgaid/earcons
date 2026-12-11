# Earcons

One notification tone per app category on an unrooted Android phone (Android 11+; developed on a Nothing Phone (3)).

## How it works

Without root, adb can't change the sound of another app's notification channels, and WhatsApp and Telegram
create a new channel for every chat anyway. So:

1. The phone's default notification sound is set to `Earcons_silent` (50 ms of silence). Every channel that
   uses the default sound goes quiet. Channels that set their own sound (Outlook, call ringtones) keep it.
2. `EarconListener` (a notification listener) sees each notification. If the system would have played the
   default sound for it, Earcons plays that app's category tone. It copies the main system rules: DND,
   silent or vibrate mode, low-importance or silent channels, alert-once updates, grouped children/summaries,
   ringing or active calls, car/watch hosts that disable effects, and one alert per app per second.

On Nothing OS, setting the default to "None" isn't enough: Nothing's generative notification sound
(`secure nt_generative_notification_enable`) takes over every default-sound channel. `enable` turns it off.

## Categories

| category | sound | apps (see `assets/categories.json`) |
|---|---|---|
| messages | marimba, 2 notes rising | WhatsApp, Telegram, Signal, Messenger, Discord, SMS, Phone, Meet, Instagram DMs |
| work | woodblock knock-knock | Gmail, Outlook, Teams, Slack, Calendar, LinkedIn, GitHub, Zoom, Drive, Notion |
| ai | glassy 4-note arpeggio | Claude, ChatGPT, Gemini, NotebookLM, Perplexity, Copilot |
| money | small bell ting-ting | Revolut, PayPal, Wallet, Wise, N26 |
| travel | vibraphone, 3 notes falling | Maps, Waze, Citymapper, Uber, Booking, Airbnb, BlaBlaCar, FlixBus, Trainline |
| life | one low bell | Amazon, Uber Eats, Deliveroo, Keep, Home, Find Hub, Fitbit, Digital Wellbeing |
| fun | two bubbly pops | Instagram feed, X, TikTok, Reddit, YouTube, Spotify, Netflix, chess, Steam, games |
| other | one soft kalimba pluck | everything not listed |

Unlisted apps whose manifest declares them a game go to `fun`; every other unlisted app goes to `other`.

## Commands

```bash
./build.sh                     # needs Android SDK platform 36 + build-tools 36.0.0, JDK 17
                               # tones are prebuilt; regenerate: uv run --with numpy python tools/make_tones.py
./device.sh install            # install/update the APK (keeps notification access)
./device.sh enable             # notification access + silent default + generative sound off
./device.sh play messages      # hear one category
./device.sh log                # live decisions: "<pkg> ch=<channel> cat=<category> -> PLAY | skip:<reason>"
./device.sh status
./device.sh disable            # restore the previous default sound (generative off) and revoke access
./device.sh uninstall          # disable, then remove the app
```

The app on the phone shows both status checks and a ▶ button per category, to learn the tones.

## Your own mapping and tones

Copy `assets/categories.json` to `local/categories.json` and edit it; tones in `local/tones/<category>.wav`
(or `.ogg`) replace the bundled ones. `local/` is git-ignored and laid over `assets/` by `./build.sh`.

## Changing the mapping without a rebuild

Push an edited copy; it is re-read on the next notification:

```bash
adb push assets/categories.json /sdcard/Android/data/dev.chakib.earcons/files/categories.json
```

Custom tones go in `/sdcard/Android/data/dev.chakib.earcons/files/tones/<category>.wav` (or `.ogg`).
To give one channel its own category, add `"package/channelId"`; channel ids are printed by `./device.sh log`.

## Limits

- If Android ever stops the listener, default-sound notifications are silent (they still vibrate) until it
  reconnects. The app screen shows whether access is granted.
- A notification-sound change made later in Settings undoes the silent default; run `./device.sh enable` again.
- Glyph behaviour with the silent default was not checked.
- Cases where Earcons may sound but the system would not: notifications an app marked silent through the
  platform's `setSilent` (hidden flag), while another app holds exclusive audio focus (e.g. the Assistant
  listening), during an insistent notification, after unsnoozing, and some repeat updates the system
  quietened in testing for reasons not found. Pre-Android-8 apps' own sounds are not detected.
  Calls are detected through the audio mode only, so a call that rings without changing it (some VoIP apps)
  can still get a tone.
- Not direct-boot aware: before the first unlock after a reboot, default-sound notifications are silent.

## License

MIT

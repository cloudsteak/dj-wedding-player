# WeddingCue

WeddingCue is an app for a DJ at a wedding. It runs on an Android tablet. The music plays from the tablet. The internet is not required once the songs are on the tablet.

This is not a Windows app and not a Mac app. A Windows 11 PC, a MacBook, or a Linux Mint computer is only used to put WeddingCue on the tablet and to try it before the wedding.

The tablet it is made for is a Lenovo Tab M10 Plus (3rd generation), with 4 GB of memory. The app needs Android 13 or newer. The screen is used sideways.

## What you can do with it

You get two players side by side. The left one is deck A. The right one is deck B. Between them is a mixer, the same idea as a small DJ mixer.

You can:

- Play a song on one deck, or play two songs at the same time and blend them.
- Load songs by hand, or let a playlist or a queue play the next song for you.
- Set up to 8 saved places in a song. These are called cue points. They belong to the song, not to the deck.
- See the shape of the song (the waveform) and jump to a place by touching it.
- Match the beat of the two songs. This moves the position only. It does not speed a song up or slow it down.
- Send the sound to the tablet speaker, or to a USB sound device such as a Pioneer DJ FLX-2.
- Control the same buttons from that USB device, or from a Bluetooth controller. Bluetooth does not carry the music. It only presses the buttons.
- Use the app in Hungarian or English, and in a dark or a light theme.

Songs must be mp3 or wav files. Files from Google Drive are copied onto the tablet first. After that, they play from the tablet with no network.

Music keeps playing when the screen turns off, and when you switch to another app. A set of about 4 hours is the goal on this tablet. There is a setting to keep the screen awake, and it starts turned off. It only keeps the screen on while WeddingCue is the app in front.

## What it does not do

These are left out on purpose. The buttons for them on a controller do nothing.

- No pitch control. Songs always play at their original speed.
- No key lock.
- No loop.
- No choice of crossfader curve. The crossfader is one straight blend, from deck A on the left to deck B on the right.
- No separate ceremony list. Guest arrival uses a playlist or a queue. The ceremony is the same two decks, with you loading each song by hand.
- No Bluetooth speaker or Bluetooth headphones. Bluetooth is for the controller only.
- No streaming. If the file is not on the tablet, it does not play.

## The five screens

The app opens on the player. There is no intro.

1. **Player.** Deck A, the mixer, and deck B. This screen does not scroll.
2. **Library.** Songs on the tablet, songs in Google Drive, and songs already downloaded from Drive.
3. **Playlists.** Named lists of songs. You can reorder them.
4. **Queue.** One list you build for the next run of songs. Adding songs takes a copy. Changing the playlist later does not change the queue.
5. **Settings.** Language, theme, screen awake, sound output, controller, storage, and the Google account.

The other screens show a bar at the bottom with the titles on deck A and deck B. Tap that bar to go back to the player. Moving between screens does not stop the music.

## How playback works

Only one mode is active. Changing mode does not cut the song that is playing.

**Manual.** You load each deck and you press play. The app does not load the next song for you. Auto mix and overlap are hidden in this mode.

**Playlist.** One playlist plays in order. Auto mix can be on or off. Overlap is how many seconds the next song spends blending in before the current song ends. It can be 0 to 30, one second at a time. The start value is 8. Playlist overlap is the same for every playlist.

**Queue.** Same idea, with its own auto mix switch and its own overlap. Those are not the playlist settings. The start value is also 8.

Auto mix starts turned off. The overlap number is still kept.

- Auto mix off: when a song ends, the next song starts from the beginning on the same deck. It is a cut. The overlap number is not used.
- Auto mix on, overlap 0: the next song starts at the end of the current song, on the other deck. It is a cut, not a blend.
- Auto mix on, overlap 1 to 30: the next song is waiting on the other deck. It starts that many seconds before the end, and the crossfader moves across during that time.

You cannot start an empty playlist or an empty queue. The button stays off, and the screen says so. A missing file stays in the list and is skipped. The last song ends and stays loaded. Nothing repeats.

If nothing is playing, start puts the first playable song on deck A and plays it. If something is already playing, start only changes the mode. The current song finishes, then the next waiting song begins.

## The mixer, cues, and sync

The sound goes through this order: gain, then Hi / Mid / Low, then the channel fader, then the crossfader, then master.

- **Gain** is Auto or Manual on each channel. Auto sets the level once when the song loads, so songs are closer in loudness. It does not move while the song plays.
- **Hi, Mid, and Low** start in the middle, which is flat. Flat puts them back to the middle. Those three words stay in English in both languages.
- **Channel faders** are up-and-down. Down is silence.
- **Crossfader** left is deck A, right is deck B, middle is both.
- **Master** is the final level. It starts at about three quarters.

You can save up to 8 cue points on a song. Tap an empty pad to save the place you are at. Tap a filled pad to jump there. The song keeps playing or stays paused, whichever it was. Press and hold a pad to remove that cue. If all 8 pads are full, remove one before you add another.

**Sync** lines this deck up with the other deck's beat. The other deck must be playing, and the song must already have beat data, or the button stays off. If this deck is paused, it starts on the beat. If it is playing, it jumps once. It does not keep correcting. Two songs with different speeds will drift apart. The app does not pull them back together.

**Auto sync** does that beat start for you on a manual start and on an automatic mix, when beat data exists and the other deck is playing.

The beats are worked out on the tablet, the first time a song is added. That work stays off the deck that is already playing. The BPM number is only for you to read.

## Sound output and the controller

Pick one output in Settings.

- **Tablet** is the speaker in the tablet.
- **Connected device** is a USB sound device. The Pioneer DJ FLX-2 is the one this app is aimed at. Other compatible USB sound devices can be used too. If none is plugged in, that choice cannot be selected, and the screen asks you to connect one.

The change is immediate and does not stop the song. If the new output is not ready, the sound stays where it was and the screen says so. If the USB device is unplugged, the sound falls back to the tablet and the screen says so.

One controller is active at a time. A wired USB controller wins over Bluetooth. The same USB cable can carry the sound and the wired control. If you unplug the wire and Bluetooth is still connected, Bluetooth takes over the buttons. The top bar shows the output name and whether the controller is none, wired, or Bluetooth.

## Language, theme, and what is remembered

The first launch follows the tablet language when that language is Hungarian or English. Otherwise it starts in Hungarian. The theme starts dark. Both can be changed in Settings, and the change is immediate.

Song titles, artist names, and file names are never translated. If a file has no tags, the file name is the title and the artist is empty.

The app remembers the language, the theme, the screen-awake switch, the last sound output, the playlists, the queue, the auto mix and overlap values, auto sync, the mixer positions, the cue points, the beat data, the downloaded files, and the library folders. It remembers the Google account until you disconnect it.

It does not remember which mode you were in, or which songs were loaded on the decks, after the app is fully closed. A new start is Manual, with empty decks.

## Google Drive

Drive is optional. Songs that are already on the tablet do not need it.

To sign in, a developer adds one line to a file named `local.properties` in this folder:

```
WEDDINGCUE_GOOGLE_WEB_CLIENT_ID=the-id-from-google-cloud
```

That file stays on the computer. It is not part of the project upload. Without that line, the rest of the app still builds and still plays local songs. Drive sign-in will not complete.

Disconnecting the Google account only stops browsing. It does not delete songs already downloaded. Clearing the cache is a separate button, and it asks you to confirm. The original file in Drive is not deleted.

## How to try it on Windows 11

1. Open [Android Studio](https://developer.android.com/studio) and download the Windows version.
2. Run the installer. Keep the suggested choices. This installs the tools the app needs. You do not need to install Java yourself.
3. On the GitHub page for this project, choose **Code**, then **Download ZIP**. Unzip it. The folder is named `dj-wedding-player`.
4. Open Android Studio. Choose **Open**, and select that folder. Wait until the bar at the bottom finishes. The first open can take several minutes. That is normal.
5. On the tablet, open Settings, then About tablet, and tap **Build number** seven times. Go back, open **Developer options**, and turn on **USB debugging**.
6. Plug the tablet into the PC with a data USB cable. On the tablet, tap **Allow**.
7. In Android Studio, the tablet name appears in the device list at the top. Press the green **Run** triangle.
8. WeddingCue opens on the tablet, sideways. The first screen is the player, in Manual mode, with both decks empty. That is correct.

If you do not have the tablet yet:

1. In Android Studio, open **Device Manager**.
2. Choose **Create Virtual Device**.
3. Pick a tablet. Download a system image that says **API 33** or higher. Finish.
4. Press the play button next to that device, then press **Run** for WeddingCue.
5. The pretend tablet is slower than the real one, and the sound comes out of the computer speakers.

A short check on the device:

1. Open **Settings**. Switch the language to English, then back to Hungarian. Switch the theme to light, then back to dark. Each change should happen straight away.
2. Open **Library**, then **On tablet**, and add a folder that contains an mp3 or a wav. Load it on deck A and press play. You should hear it.
3. Load a second song on deck B. Move the crossfader from left to right. The sound should move from A to B.
4. Tap an empty cue pad, then tap it again. The song should jump back to that place.
5. Open **Playlists**, create a list, add two songs, and start it. Turn **Auto mix** on and set **Overlap** to 8. Near the end of the first song, the next song should start on the other deck.
6. Open **Queue**, add a song, and start the queue. Its overlap is separate from the playlist overlap.
7. If you have an FLX-2, plug it in with USB. In Settings, choose that device as the output. The music should move to it without stopping. Unplug it. The music should return to the tablet, and a message should say so.

## How to try it on a MacBook

The steps are the same idea as on Windows 11.

1. Open [Android Studio](https://developer.android.com/studio) and download the Mac version.
2. If you are not sure which Mac you have, open the Apple menu and choose **About This Mac**. If it says M1, M2, M3, or M4, choose the Apple silicon download. If it says Intel, choose the Intel download.
3. Open the downloaded file and drag Android Studio to **Applications**.
4. The first time you open it, the Mac may block it because it came from the internet. Open **System Settings**, then **Privacy & Security**, and choose **Open Anyway**.
5. Download the project ZIP from GitHub, unzip it, and in Android Studio choose **Open** on the `dj-wedding-player` folder. Wait until the setup finishes.
6. Turn on USB debugging on the tablet, the same way as in the Windows steps. Use a cable that carries data, not a charge-only cable.
7. Plug the tablet in, tap **Allow** on the tablet, and press the green **Run** triangle.
8. Walk through the same short check as on Windows.

The pretend tablet, from **Device Manager**, works on a MacBook too.

## How to try it on Linux Mint

1. Open [Android Studio](https://developer.android.com/studio) and download the Linux version.
2. Unpack the downloaded file. Inside it, start `studio.sh`. You can also make a menu shortcut from Android Studio the first time it offers one.
3. Download the project ZIP, unzip it, and open the `dj-wedding-player` folder. Wait until the setup finishes.
4. Turn on USB debugging on the tablet and plug it in. If the tablet does not appear, unplug it, plug it in again, and tap **Allow** on the tablet.
5. Press the green **Run** triangle, then walk through the same short check.

The pretend tablet from **Device Manager** works here too.

## Automatic tests in this project

These checks do not need the tablet. They are the tests that run for every pull request:

- **Unit tests** check the rules: overlap is 0 to 30 and starts at 8, a song stops at 8 cues, the crossfader is one straight blend, sync moves position and does not change the speed, a missing song is skipped, and the pitch, tempo, and loop buttons on the FLX-2 do nothing.
- **Lint** checks the Android project for common mistakes.
- **Debug build** checks that the app still compiles into an installable package.

On Windows 11, open PowerShell in the `dj-wedding-player` folder and run:

```
.\gradlew.bat testDebugUnitTest lint assembleDebug
```

On a MacBook or on Linux Mint, open Terminal in that folder and run:

```
./gradlew testDebugUnitTest lint assembleDebug
```

The first run downloads the build tools. When the last lines say `BUILD SUCCESSFUL`, the checks passed.

Android Studio already includes Java. If you run the commands above without Android Studio and the computer says Java is missing, install Temurin 17 from [Adoptium](https://adoptium.net) and run the command again.

The same three checks run on GitHub for every pull request. The workflow file is `.github/workflows/checks.yml`.

## License

WeddingCue is released under the Apache License 2.0. See `LICENSE`.

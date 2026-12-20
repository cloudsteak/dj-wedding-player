# WeddingCue

WeddingCue is an app for a DJ at a wedding. It runs on an Android tablet. The music plays from the tablet. The internet is not required once the songs are on the tablet.

This is not a Windows app and not a Mac app. A Windows 11 PC, a MacBook, or a Linux Mint computer is only used to put WeddingCue on the tablet and to try it before the wedding.

The tablet it is made for is a Lenovo Tab M10 Plus (3rd generation), with 4 GB of memory. The app needs Android 13 or newer. The screen is used sideways.

This build is version 1.0.0. The version code is 1. Settings shows the same numbers.

## Contents

- [What you can do with it](#what-you-can-do-with-it)
- [What it does not do](#what-it-does-not-do)
- [Music rights](#music-rights)
- [The five screens](#the-five-screens)
- [How playback works](#how-playback-works)
- [The mixer, cues, and sync](#the-mixer-cues-and-sync)
- [Sound output and the controller](#sound-output-and-the-controller)
- [Language, theme, and what is remembered](#language-theme-and-what-is-remembered)
- [Google Drive](#google-drive)
  - [What you need before you start](#what-you-need-before-you-start)
  - [1. Create a Google Cloud project](#1-create-a-google-cloud-project)
  - [2. Turn on the Google Drive API](#2-turn-on-the-google-drive-api)
  - [3. Set up the permission screen](#3-set-up-the-permission-screen)
  - [4. Find the SHA-1 fingerprint of this computer](#4-find-the-sha-1-fingerprint-of-this-computer)
  - [5. Create the Android client](#5-create-the-android-client)
  - [6. Create the web client and copy its id](#6-create-the-web-client-and-copy-its-id)
  - [7. Put the client id on this computer](#7-put-the-client-id-on-this-computer)
  - [8. Build again and install on the tablet](#8-build-again-and-install-on-the-tablet)
  - [9. If connection fails](#9-if-connection-fails)
  - [Disconnect, cache, and a missing file](#disconnect-cache-and-a-missing-file)
  - [Backup and restore](#backup-and-restore)
- [How to try it on Windows 11](#how-to-try-it-on-windows-11)
- [How to try it on a MacBook](#how-to-try-it-on-a-macbook)
- [How to try it on Linux Mint](#how-to-try-it-on-linux-mint)
- [How to put it on the real tablet](#how-to-put-it-on-the-real-tablet)
- [Automatic tests in this project](#automatic-tests-in-this-project)
- [License](#license)

## What you can do with it

You get two players side by side. The left one is deck A. The right one is deck B. Between them is a mixer, the same idea as a small DJ mixer.

You can:

- Play a song on one deck, or play two songs at the same time and blend them.
- Load songs by hand, or let a playlist or a queue play the next song for you.
- Set up to 8 saved places in a song. These are called cue points. They belong to the song, not to the deck.
- See the shape of the song (the waveform) and jump to a place by touching it.
- Match the beat of the two songs. This moves the position only. It does not speed a song up or slow it down.
- Send the sound to the tablet speaker, to a 3.5 mm jack when the tablet has one, to a Bluetooth speaker that is already connected, to a USB sound device such as a Pioneer DJ FLX-2, or to a jack/RCA converter plugged into the USB-C port.
- Control the same buttons from that USB device, or from a Bluetooth controller. Bluetooth can also carry the music to a speaker. The controller and the speaker are chosen separately.
- Use the app in Hungarian or English, and in a dark or a light theme.

Songs must be mp3 or wav files. Files from Google Drive are copied onto the tablet first. After that, they play from the tablet with no network.

Music keeps playing when the screen turns off, and when you switch to another app. A set of about 4 hours is the goal on this tablet. There is a setting to keep the screen awake, and it starts turned off. It only keeps the screen on while WeddingCue is the app in front.

## What it does not do

These are left out on purpose. The buttons for them on a controller do nothing.

- Tempo and Master Tempo are per deck. Sync can match the other deck's BPM, including half and double time, and can hold the phase.
- No key lock.
- No loop.
- No separate ceremony list. Guest arrival uses a playlist or a queue. The ceremony is the same two decks, with you loading each song by hand.
- No streaming. If the file is not on the tablet, it does not play.

## Music rights

WeddingCue does not supply music. Songs come from a folder on the tablet or from the user's own Google Drive. CloudMentor does not check whether a recording may be stored or played, and accepts no responsibility for that. The person who loads a song is responsible for having the right to store it, play it, and play it in public.

## The five screens

The app opens on the player. There is no intro.

1. **Player.** Deck A, the mixer, and deck B. This screen does not scroll.
2. **Library.** Songs on the tablet, songs in Google Drive, and songs already downloaded from Drive.
3. **Playlists.** Named lists of songs. Drag the handle to reorder them. Key and BPM sit beside the title. A song already in the list asks before it is added again. A is always the first load button, then B. They use the deck colors. Load and Autoplay both return to the player. Key beside the title is Classic (C, Am) or Camelot (1A, 1B), and starts as Camelot. Remove is an icon and asks first.
4. **Queue.** One list you build for the next run of songs. Drag the handle to reorder. Key and BPM sit beside the title. Load and Autoplay both return to the player. Remove asks first. Adding songs takes a copy. Changing the playlist later does not change the queue.
5. **Settings.** Language, theme, deck colors, key notation, crossfader curve, eject lock, screen awake, sound output, controller, storage, and the Google account.

The other screens show a bar at the bottom with the titles on deck A and deck B. Tap that bar to go back to the player. Moving between screens does not stop the music.

The open button beside Cue opens the place the last song was loaded from, on either deck, and scrolls to that song. The song you pick goes on the deck whose button you pressed. Before any song has been loaded, it opens a choice of playlists, the queue, or the library.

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

If nothing is playing, start puts the first playable song on deck A and plays it. If the crossfade time is above 0, Autoplay also turns Auto mix on so the overlap is used. If something is already playing, start only changes the mode. The current song finishes, then the next waiting song begins.

**Eject lock** starts turned on. When it is on, a playing deck will not take a new song. Stop that deck first. A playlist or a queue still loads its next song by itself.

## The mixer, cues, and sync

The sound goes through this order: gain, then Hi / Mid / Low, then the channel fader, then the crossfader, then master.

- **Gain** is Auto or Manual on each channel. Auto sets the level once when the song loads, so songs are closer in loudness. It does not move while the song plays.
- **Hi, Mid, and Low** start in the middle, which is flat. Full up is +6 dB. In EQ mode, full down is −26 dB. In Isolator mode, full down silences that band. Isolator is chosen in Settings and starts turned off. Flat puts a knob back to the middle. Those three words stay in English in both languages.
- **Channel faders** are up-and-down. Down is silence.
- **Crossfader** left is deck A, right is deck B, and in the middle both stay at full level, the same as at their own end stop. It is a handle on a flat rail, not a fill bar. Autoplay moves it to the deck that is playing. The curve is chosen in Settings: Slow fade (the start), Slow cut, Fast cut, or Transition.
- **Master** is the final level. It starts at about three quarters.

You can save up to 8 cue points on a song. Tap an empty pad to save the place you are at. Tap a filled pad to jump there and start the song from that point. When Gate cue is on, it jumps there and playback stops. Hold the pad and the song starts from there and keeps playing. Hold Shift and press a pad to remove that cue. If all 8 pads are full, remove one before you add another.

Cue, beside play, is a separate point. While the song plays, it returns there and pauses. A short press does not start the song. While the song is paused away from that point, a short press saves the current place. Hold Cue and the song starts from the cue point and keeps playing, including after Smart cue has moved the point. The point belongs to the song and starts at the beginning of a newly loaded song.

**Sync** lines this deck up with the other deck's beat. The other deck must be playing, and the song must already have beat data, or the button stays off. If this deck is paused, it starts on the beat. If it is playing, it jumps once. It does not keep correcting. Two songs with different speeds will drift apart. The app does not pull them back together.

**Auto sync** does that beat start for you on a manual start and on an automatic mix, when beat data exists and the other deck is playing.

The beats are worked out on the tablet, the first time a song is added. That work stays off the deck that is already playing. The BPM number is only for you to read.

## Sound output and the controller

Pick one output in Settings.

- **Tablet** is the speaker in the tablet.
- **Jack** is the 3.5 mm headphone output. It appears when the tablet has that socket and a plug is connected.
- **Bluetooth** is a speaker or headphones already connected in Android. Connect it in the tablet settings first. It then appears here. This is separate from the Bluetooth controller.
- **USB** is a USB sound device. The Pioneer DJ FLX-2 is the one this app is aimed at. Other compatible USB sound devices can be used too.
- **USB-C** is a jack or RCA converter cable (digital to analog, or analog to digital) plugged into the USB-C port. Android shows it when it recognizes that cable. If Android reports the converter as a USB sound device, it appears on the USB row.

A choice that is not connected cannot be selected. The change is immediate and does not stop the song. If the new output is not ready, the sound stays where it was and the screen says so. If the selected output is unplugged, the sound falls back to the tablet and the screen says so.

One controller is active at a time. A wired USB controller wins over Bluetooth. The same USB cable can carry the sound and the wired control. If you unplug the wire and Bluetooth is still connected, Bluetooth takes over the buttons. The top bar shows the output name and whether the controller is none, wired, or Bluetooth.

## Language, theme, and what is remembered

The first launch follows the tablet language when that language is Hungarian or English. Otherwise it starts in Hungarian. The theme starts dark. Both can be changed in Settings, and the change is immediate.

Song titles, artist names, and file names are never translated. If a file has no tags, the file name is the title and the artist is empty.

The app remembers the language, the theme, the screen-awake switch, the last sound output, the playlists, the queue, the auto mix and overlap values, auto sync, smart cue, gate cue, isolator, crossfader curve, eject lock, key notation, the deck colors, the mixer positions, the cue points, the beat data, the downloaded files, and the library folders. It remembers the Google account until you disconnect it.

It does not remember which mode you were in, or which songs were loaded on the decks, after the app is fully closed. A new start is Manual, with empty decks.

## Google Drive

Drive is optional. Songs that are already on the tablet do not need any of this. You only do these steps if you want to browse Google Drive inside WeddingCue and copy mp3 or wav files onto the tablet.

WeddingCue does not stream. It downloads a file into the tablet, then plays that copy. It can only see files. It does not change or delete anything in Drive.

You do the Google Cloud steps once. After that, every computer that builds the app needs the same client id in its own `local.properties` file. The app reads that id when it is built. Changing the file does nothing until you build again and install the app on the tablet again.

Leave the app in **Testing**. That is the right choice for one DJ and one tablet. Do not publish it to production. Google would then have to review the Drive permission, and that can take a long time.

### What you need before you start

- A Google account that can open [Google Cloud Console](https://console.cloud.google.com/).
- The Google account that owns the music. It can be the same account.
- The tablet on the internet for browsing and downloading. Playback of songs already downloaded does not need the internet.
- Android Studio opened on the `dj-wedding-player` folder, with one successful build already done. The sections for Windows 11, MacBook, and Linux Mint explain that build.

### 1. Create a Google Cloud project

1. Open [Google Cloud Console](https://console.cloud.google.com/) and sign in.
2. In the top bar, click the project name. Then click **New project**.
3. Project name: `WeddingCue`. You can leave the organization as "No organization".
4. Click **Create**. Wait until the new project is selected in the top bar. If it is not, open the project list and choose `WeddingCue`.

Every later step must be done inside this project. If the wrong project is selected, the app will not sign in.

### 2. Turn on the Google Drive API

1. Open [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com) while the `WeddingCue` project is selected.
2. Click **Enable**.
3. Wait until the button changes to **Manage** or the page says the API is enabled.

### 3. Set up the permission screen

Google asks the DJ, on the tablet, for permission to see Drive files. You configure that question here.

The menu name depends on the age of the console. It is either **APIs & Services → OAuth consent screen**, or **Google Auth platform**.

1. Open [the OAuth consent screen](https://console.cloud.google.com/apis/credentials/consent). If Google sends you to **Google Auth platform**, use **Branding**, **Audience**, and **Data Access** there. The fields are the same.
2. If it asks for a user type, choose **External**. Then click **Create**.
3. App name: `WeddingCue`.
4. User support email: your own email.
5. Developer contact email: your own email.
6. Save.
7. Open **Data Access**, or the **Scopes** step. Click **Add or remove scopes**.
8. Find the Google Drive API and tick these three scopes:

   `https://www.googleapis.com/auth/drive.readonly`

   `https://www.googleapis.com/auth/drive.appdata`

   `https://www.googleapis.com/auth/drive.file`

   The first one lets WeddingCue see and download mp3 and wav files. The other two are only for the settings backup: one hidden file on the Google account, and one `WeddingCue-backup.json` file in Drive. Do not tick a scope that says the app can change or delete every file in Drive.
9. Save. If there is a **Save and continue**, click through until the consent screen is stored.
10. Open **Audience**, or the **Test users** step. Under **Test users**, click **Add users**.
11. Type the Gmail address that will sign in on the tablet. That is the account that owns the music. Click **Add**, then **Save**.

Only those test users can sign in while the app stays in Testing. If the DJ uses a different Gmail, add that address too.

In Testing, Google may ask that account to sign in again after about 7 days. A few days before the wedding, open Drive in the app once while the tablet is online. If it asks you to connect again, do it. Songs already downloaded keep playing either way.

### 4. Find the SHA-1 fingerprint of this computer

Google only accepts the app if it knows the signature of the build on this computer. A debug build from Android Studio uses the debug keystore. Each computer has its own.

1. Open a terminal in the `dj-wedding-player` folder. In Android Studio that is **View → Tool Windows → Terminal**.
2. On Windows 11 run:

   ```
   .\gradlew.bat signingReport
   ```

   On a MacBook or on Linux Mint run:

   ```
   ./gradlew signingReport
   ```

3. Wait until it finishes. In the text, find the block whose variant is **debug**. It looks like this:

   ```
   Variant: debug
   Config: debug
   Store: C:\Users\you\.android\debug.keystore
   Alias: AndroidDebugKey
   SHA1: AB:CD:EF:12:34:56:78:90:AB:CD:EF:12:34:56:78:90:AB:CD:EF:12
   ```

4. Copy the whole **SHA1** value, including the colons. Do not copy SHA-256.

If the report says the keystore does not exist, build the app once (`.\gradlew.bat assembleDebug` on Windows, `./gradlew assembleDebug` on a Mac or Linux Mint) and run `signingReport` again. The first Android build creates the debug keystore.

The debug keystore path is:

- Windows 11: `C:\Users\your-name\.android\debug.keystore`
- MacBook and Linux Mint: `/Users/your-name/.android/debug.keystore` or `/home/your-name/.android/debug.keystore`

If you build on two computers, run `signingReport` on each one. You will add one Android client per SHA-1 in the next step. The web client id stays the same.

### 5. Create the Android client

1. Open [Credentials](https://console.cloud.google.com/apis/credentials).
2. Click **Create credentials**, then **OAuth client ID**.
3. If Google asks you to configure the consent screen first, finish section 3 and come back.
4. Application type: **Android**.
5. Name: `WeddingCue Android`.
6. Package name: `app.weddingcue`. Type it exactly like that. No spaces.
7. SHA-1 certificate fingerprint: paste the SHA1 from section 4.
8. Click **Create**.

You do not copy a secret from this client. Google recognizes the app by the package name plus the SHA-1.

If you have a second computer, click **Create credentials** again and make another Android client with the same package name and the other SHA-1. Name it `WeddingCue Android Mac` or `WeddingCue Android Windows` so you can tell them apart.

A release build, the kind you sign with your own keystore, has a different SHA-1. The green **Run** button in Android Studio does not use that. You only need a release client if you later install a release package. Create one more Android client then, with that SHA-1, still using the package name `app.weddingcue`.

### 6. Create the web client and copy its id

The app also needs a web client id. It is not a website. It is the id WeddingCue sends when the DJ signs in.

1. On the same Credentials page, click **Create credentials**, then **OAuth client ID**.
2. Application type: **Web application**.
3. Name: `WeddingCue web client`.
4. Leave **Authorized JavaScript origins** empty.
5. Leave **Authorized redirect URIs** empty.
6. Click **Create**.
7. Copy the **Client ID**. It ends with `.apps.googleusercontent.com`. It looks like `123456789012-abcdef.apps.googleusercontent.com`.
8. Do not copy the client secret. Do not put the secret in the app, in this README, or in git.

If you close the dialog too soon, open the web client in the credentials list. The client id is on its detail page.

### 7. Put the client id on this computer

1. In the `dj-wedding-player` folder, open the file `local.properties`. It sits next to `settings.gradle.kts`, not inside the `app` folder. Android Studio usually creates it on the first build. If it is missing, create it.
2. Leave the `sdk.dir=...` line as it is. Add this line under it. Paste your own client id. Do not add quotes. Do not add spaces around the `=`.

   ```
   WEDDINGCUE_GOOGLE_WEB_CLIENT_ID=123456789012-abcdef.apps.googleusercontent.com
   ```

3. Save the file.

`local.properties` is listed in `.gitignore`. Git does not upload it. That is what you want. Each computer keeps its own copy. The client id on every computer is the same web client id from section 6.

### 8. Build again and install on the tablet

The id is copied into the app at build time. An app that is already on the tablet does not see the new line.

1. In Android Studio, choose **Build → Rebuild Project**. Or, in the terminal:

   Windows 11:

   ```
   .\gradlew.bat assembleDebug
   ```

   MacBook or Linux Mint:

   ```
   ./gradlew assembleDebug
   ```

2. Press the green **Run** triangle and install onto the tablet again.
3. On the tablet, turn on Wi-Fi.
4. In WeddingCue, open **Settings**. Find **Google account**. It should say **Not connected**. Tap **Connect**.
   You can also open **Library**, then **Google Drive**, then **Connect**. Both buttons start the same sign-in.
5. Pick the Gmail address you added as a test user. If Google shows a warning that the app is not verified, that is normal in Testing. Choose **Continue** or **Advanced**, then continue, and allow the Drive permission.
6. Come back to WeddingCue. The Google account line should show that email.
7. Open **Library**, then **Google Drive**. You should see **My Drive**. Tap a folder. Only folders, mp3 files, and wav files are listed.
8. Tap **Download** on one song. A progress line appears. When it finishes, open **Downloaded**. The song is there, and **To A** and **To B** are available. Load it and press play.

Until the download finishes, that Drive row cannot be loaded onto a deck.

### 9. If connection fails

The app says **The Google account could not be connected.** Check these in order:

1. The tablet is online. Drive browsing says **A network connection is needed to browse.** when it is not.
2. The project selected in Google Cloud is `WeddingCue`, and the Drive API is enabled.
3. The Gmail you picked is listed under test users.
4. The Android client package name is exactly `app.weddingcue`.
5. The SHA-1 on that Android client is the **debug** SHA-1 from the computer that installed this build. A SHA-1 from another computer will not match.
6. `local.properties` contains `WEDDINGCUE_GOOGLE_WEB_CLIENT_ID` with the web client id, not the client secret, and not the Android client name.
7. You rebuilt the app and installed it again after saving `local.properties`.
8. The Drive API is enabled, and the consent screen includes `drive.readonly`, `drive.appdata`, and `drive.file`.

Wait one or two minutes after creating the clients, then try **Connect** again. Google sometimes takes that long to recognize a new SHA-1.

### Disconnect, cache, and a missing file

**Disconnect** only stops browsing. Songs already downloaded stay on the tablet.

**Clear cache** in Settings asks you to confirm. It removes the downloaded copies. It does not delete the original in Drive. If you download the same Drive file again, the cue points and the beat data come back.

A playlist or queue row whose file is gone stays in place and shows that it is unavailable. Autoplay skips it. It cannot be loaded.

### Backup and restore

In **Settings**, under **Backup**, you can save every setting and bring it back. The backup includes the language, theme, keep awake, audio output, mixer, auto mix, overlap, auto sync, smart cue, gate cue, isolator, crossfader curve, eject lock, key notation, deck colors, playlists, queue, cue points, beat data, and library folders. It does not copy the music files.

There are three places:

- **Save to the tablet** asks where to put `WeddingCue-backup.json` on the tablet.
- **Save to the Google account** puts a hidden backup on that Google account. Connect the account first. It does not appear among your songs.
- **Save to Google Drive** puts `WeddingCue-backup.json` in My Drive.

Restore asks you to confirm, because it replaces the settings, playlists, queue, and cue points that are on the tablet now. If Google asks for permission again, allow the backup scopes from the setup steps, then try the button once more.

## How to try it on Windows 11

1. Open [Android Studio](https://developer.android.com/studio) and download the Windows version.
2. Run the installer. Keep the suggested choices. This installs the tools the app needs. You do not need to install Java yourself.
3. Open PowerShell and clone this project. Git creates a folder named `dj-wedding-player`.

   ```
   git clone https://github.com/cloudsteak/dj-wedding-player.git
   ```

   Git has to be installed. If PowerShell says the command is not found, install Git from [git-scm.com](https://git-scm.com/) and run the command again.
4. Open Android Studio. Choose **Open**, and select the `dj-wedding-player` folder. Wait until the bar at the bottom finishes. The first open can take several minutes. That is normal.
5. In Android Studio, open **Device Manager**.
6. Choose **Create Virtual Device**.
7. Pick a tablet. Download a system image that says **API 33** or higher. Finish.
8. In that device list, press the triangle on the same row as the tablet you just made. This only turns the pretend tablet on. A separate window opens. Wait until it shows the Android home screen. WeddingCue is not on it yet.
9. Go back to the project window. The green triangle may be named **Run 'All tests'**. Above that name, open the dropdown and choose **App**.
10. In that same top bar, the device list should name the pretend tablet. If it does not, open it and choose that tablet.
11. Press the green triangle. It builds WeddingCue and opens it on the pretend tablet. If the name is still **Run 'All tests'**, **App** is not chosen yet, and the triangle only runs the checks. The first start can take a few minutes.
12. WeddingCue opens sideways. The first screen is the player, in Manual mode, with both decks empty. That is correct. The sound comes out of the computer speakers. The pretend tablet is slower than a real one.

A short check on the pretend tablet:

1. Open **Settings**. Switch the language to English, then back to Hungarian. Switch the theme to light, then back to dark. Each change should happen straight away.
2. Open **Library**, then **On tablet**, and add a folder that contains an mp3 or a wav. Load it on deck A and press play. You should hear it.
3. Load a second song on deck B. Move the crossfader from left to right. The sound should move from A to B.
4. Tap an empty cue pad, then tap it again. The song should jump back to that place.
5. Open **Playlists**, create a list, add two songs, and start it. Turn **Auto mix** on and set **Overlap** to 8. Near the end of the first song, the next song should start on the other deck.
6. Open **Queue**, add a song, and start the queue. Its overlap is separate from the playlist overlap.
7. In **Settings**, under **Audio output**, the tablet speaker is listed. Choose it if it is not already selected. On the pretend tablet the music plays through the computer speakers.

## How to try it on a MacBook

The steps are the same idea as on Windows 11.

1. Open [Android Studio](https://developer.android.com/studio) and download the Mac version.
2. If you are not sure which Mac you have, open the Apple menu and choose **About This Mac**. If it says M1, M2, M3, or M4, choose the Apple silicon download. If it says Intel, choose the Intel download.
3. Open the downloaded file and drag Android Studio to **Applications**.
4. The first time you open it, the Mac may block it because it came from the internet. Open **System Settings**, then **Privacy & Security**, and choose **Open Anyway**.
5. In Terminal, clone this project, then in Android Studio choose **Open** on the `dj-wedding-player` folder. Wait until the setup finishes.

   ```
   git clone https://github.com/cloudsteak/dj-wedding-player.git
   ```

   Git has to be installed. If Terminal says the command is not found, install Git and run the command again. On a Mac you can install it by running `xcode-select --install`.
6. Create the pretend tablet in **Device Manager**, the same way as on Windows. Turn it on, then build and open WeddingCue, the same way as in steps 8 to 11 there.
7. Walk through the same short check as on Windows.

## How to try it on Linux Mint

1. Open [Android Studio](https://developer.android.com/studio) and download the Linux version.
2. Unpack the downloaded file. Inside it, start `studio.sh`. You can also make a menu shortcut from Android Studio the first time it offers one.
3. In Terminal, clone this project, then open the `dj-wedding-player` folder. Wait until the setup finishes.

   ```
   git clone https://github.com/cloudsteak/dj-wedding-player.git
   ```

   Git has to be installed. If Terminal says the command is not found, install Git from the Software Manager and run the command again.
4. Create the pretend tablet in **Device Manager**, the same way as on Windows. Turn it on, then build and open WeddingCue, the same way as in steps 8 to 11 there.
5. Walk through the same short check.

## How to put it on the real tablet

Trying the app does not need the Lenovo. Do this only when that tablet is in front of you.

1. On the tablet, open Settings, then About tablet, and tap **Build number** seven times. That unlocks a hidden menu. Go back, open **Developer options**, and turn on **USB debugging**. This lets the computer install WeddingCue over the cable.
2. Plug the tablet into the computer with a data USB cable. On the tablet, tap **Allow**.
3. In Android Studio, the green triangle may be named **Run 'All tests'**. Above that name, open the dropdown and choose **App**. The device list in that same top bar should name the real tablet. Press the green triangle.
4. WeddingCue opens on the tablet, sideways.
5. In **Settings**, under **Audio output**, the tablet speaker is always listed. A 3.5 mm jack, a Bluetooth speaker, a USB device such as the FLX-2, or a USB-C jack/RCA converter appears only after it is connected. Choose one. The music should move to it without stopping. Unplug it. The music should return to the tablet, and a message should say so.

## Automatic tests in this project

These checks do not need the tablet. They are the tests that run for every pull request:

- **Unit tests** check the rules: overlap is 0 to 30 and starts at 8, a song stops at 8 cues, every crossfader curve keeps both decks full in the middle, sync moves position and does not change the speed, a missing song is skipped, and the pitch, tempo, and loop buttons on the FLX-2 do nothing.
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

Tablet tests are a separate command. `connectedDebugAndroidTest` does not accept `--tests`. On Windows, in PowerShell, with the tablet connected:

```
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.EncoderDelayTest"
```

One method, for example the Sonic tempo step:

```
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo2Sonic"
```

The quotes are required in PowerShell. The debug app id is `app.weddingcue.debug`, so this does not uninstall a Play release of `app.weddingcue`.

## Running instrumented tests – Windows / PowerShell

### 1. One-time computer setup

This saves the settings for the current Windows user, without administrator rights. Run it in PowerShell from the project root. Replace the JDK example with your actual JDK path.

```powershell
$sdk = (Get-Content .\local.properties | Where-Object { $_ -like 'sdk.dir=*' }) -replace '^sdk.dir=','' -replace '\\\\','\' -replace '\\:',':'
if (-not $sdk) { $sdk = "$env:LOCALAPPDATA\Android\Sdk" }
$pt = Join-Path $sdk 'platform-tools'
[Environment]::SetEnvironmentVariable('JAVA_HOME', '<JDK path, e.g. C:\Users\<user>\.jdks\jbr-21.x>', 'User')
[Environment]::SetEnvironmentVariable('ANDROID_HOME', $sdk, 'User')
$userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
if ($userPath -notlike "*$pt*") { [Environment]::SetEnvironmentVariable('Path', "$userPath;$pt", 'User') }
```

- Find the JDK path in Android Studio under **Settings → Build Tools → Gradle → Gradle JDK**, or in `%USERPROFILE%\.jdks`.
- Restart every PowerShell window, Android Studio, and your editor after the setup.
- Check the setup with `adb devices` and `java -version`.

### 2. Prepare the tablet

Turn on USB debugging and connect the tablet. `adb devices` must list it with the status `device`.

If an emulator is also running, tests would run on both devices and `adb logcat` would report `more than one device`. In each PowerShell window that uses adb, select the tablet:

```powershell
$env:ANDROID_SERIAL = "<tablet serial number from adb devices>"
```

For tablet-only tests, stop the emulator before running Gradle.

### 3. Debug build

The debug build is a separate app, `app.weddingcue.debug` (**WeddingCue DEBUG**). It does not change the Play-installed release, `app.weddingcue`.

**Warning:** `connectedDebugAndroidTest` removes the debug app and its data, including loaded songs and analyses, at the end of the run. To inspect the app manually afterwards, install it again:

```powershell
.\gradlew.bat :app:installDebug
```

### 4. Collect logs

In a separate PowerShell window, from the project root, run:

```powershell
adb logcat -c
adb logcat -s T2 TEMPO2 TEMPO3 TEMPO5 WaveformClock | Out-File -Encoding utf8 meresek.txt
```

The window will appear to be waiting while collecting logs. Stop it with Ctrl+C; the file is fully written when collection stops. In Windows PowerShell, `>` writes UTF-16, so use `Out-File -Encoding utf8` instead.

### 5. Run the tests

In another PowerShell window, from the project root, run these one at a time. `connectedDebugAndroidTest` does **not** accept `--tests`. Quote the runner argument in PowerShell and separate a method name with `#`.

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.EncoderDelayTest"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo2Sonic"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo2AudioTrack"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo3VinylAudioTrack"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo3MasterTempoAudioTrack"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.TempoProbeTest#tempo5"
```

| Test | What it measures | Approximate time | Logcat tag |
| --- | --- | --- | --- |
| `EncoderDelayTest` | Encoder delay and grid/player agreement across five formats, within ±2 ms | 2 minutes | `T2` |
| `tempo2Sonic` | Sonic reaction time. It logs the result and does not fail the 300 ms bar | 2 minutes | `TEMPO2` |
| `tempo2AudioTrack` | AudioTrack reaction time. Median must be ≤ 300 ms | 2 minutes | `TEMPO2` |
| `tempo3VinylAudioTrack`, `tempo3MasterTempoAudioTrack` | Tempo accuracy on the AudioTrack path. Two minutes at rate 1.00, then ten minutes. The logged error is raw minus that baseline | 12 minutes each | `TEMPO3` |
| `tempo5` | Two-deck sync lock on the AudioTrack path | 10 minutes | `TEMPO5` |

### 6. Results

- HTML: `app\build\reports\androidTests\connected\debug\index.html`
- XML: `app\build\outputs\androidTest-results\connected\`
- Logcat tags: `T2`, `TEMPO2`, `TEMPO3`, `TEMPO5`, `WaveformClock`.

Each run overwrites the previous report. Save it after each run, using a different destination name each time:

```powershell
Copy-Item .\app\build\reports\androidTests\connected\debug -Destination .\test-report-EncoderDelayTest -Recurse
```

## License / Licenc

Copyright © 2026 CloudMentor (Kiss Tibor, sole proprietor / egyéni vállalkozó). All rights reserved. / Minden jog fenntartva.

The full terms are in `LICENSE`, in Hungarian and in English. If the two texts differ, the Hungarian text prevails. A teljes szöveg a `LICENSE` fájlban van, magyarul és angolul. Eltérés esetén a magyar szöveg az irányadó.

WeddingCue is proprietary software. Written permission from the copyright holder is required before anyone may copy, modify, fork, reuse, or distribute this software, or use its source. Permission can be requested at info@cloudmentor.hu.

A WeddingCue zárt, tulajdonosi szoftver. A másoláshoz, a módosításhoz, a forkhoz, az újrafelhasználáshoz, a terjesztéshez és a forrás felhasználásához a jogosult előzetes írásos hozzájárulása kell. Engedély az info@cloudmentor.hu címen kérhető.

An unmodified copy obtained from the copyright holder, or from the official Google Play listing, may be installed and run on the recipient's own device, including at a wedding. Changing the app, forking it, reusing it, or passing it on still requires separate written permission.

A jogosulttól vagy a hivatalos Google Play-adatlapról származó módosítatlan példány a saját készülékre telepíthető és ott futtatható, esküvőn is. A módosítás, a fork, az újrafelhasználás és a továbbadás továbbra is külön írásos hozzájáruláshoz kötött.

A published version whose `LICENSE` file is the Apache License 2.0 stays under that Apache license. This proprietary license applies to every version that carries this text. The Apache grant covers only the version published with it.

Amelyik közzétett változat `LICENSE` fájlja az Apache License 2.0 szövege, arra a változatra az Apache licenc vonatkozik. Ez a zárt licenc minden olyan változatra szól, amelyben ez a szöveg szerepel. Az Apache-engedély csak az azzal közzétett változatra terjed ki.

Libraries from other authors keep their own licenses. Those licenses cover those libraries. WeddingCue itself is covered by `LICENSE`.

A más szerzőktől származó könyvtárak a saját licencük alatt maradnak. Azok a licencek az adott könyvtárra szólnak. A WeddingCue-t a `LICENSE` fedi.

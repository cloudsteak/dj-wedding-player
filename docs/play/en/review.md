# Review, permissions, and rating

Use these for the Play Console declarations. They are not store listing text.

## Access for the reviewer

There is no separate password. The player can be tried with files on the tablet and without a Google account.

This note can be entered as written:

```text
WeddingCue opens without a password. Local music, the two decks, cue points, and saving a backup file can be tried with the tablet’s own storage. Google Drive connects only with a Gmail address that is listed as an OAuth test user while the consent screen stays in Testing. Test account: [the test Gmail address].
```

Replace the bracketed part with the real test address if Google also opens Drive.

## Foreground service

Type: media playback.

```text
The service runs while music is playing so the sound continues after the screen turns off during a wedding or another event. Stopping playback stops the service.
```

## Permissions

| Permission | Why it is needed |
| --- | --- |
| Internet, network state | Google Drive, and showing when the network is missing. |
| Notifications, foreground service, media playback | Showing and continuing playback. |
| Wake lock | Playback keeps running while a track is playing. |
| Modify audio settings | Volume and the selected output: tablet, jack, Bluetooth, USB, or USB-C. |
| Bluetooth connect and Bluetooth scan | A connected Bluetooth speaker and a MIDI controller. The scan does not use location. |

There is no general photo or music-library permission. The folder comes from the system file picker.

## Content rating

Complete the IARC questionnaire in the console. The facts about the app:

- It is not a game.
- It has no violence, fear, profanity, gambling, purchases, or messages between users.
- The user loads their own music.
- It does not share location.
- The audience is 18 and older.

Enter the rating the questionnaire returns. Do not pick a stricter or looser label by hand.

## Ads and purchases

There are no ads. There are no in-app purchases. There is no news, finance, health, or government feature.

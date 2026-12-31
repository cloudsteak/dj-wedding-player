# AIFF measurement

Measured on tablet HGR3N0MT, 2026-12-28. App source was not changed.

## Source

`loopclick.wav` is a click track. The equivalence source is the first 60 seconds
of the longest tablet WAV, `Block & Crown-Funky Town.wav`: stereo, 24-bit,
44100 Hz, WAVE_FORMAT_EXTENSIBLE.

AIFF 16-bit keeps the high 16 bits of each 24-bit sample. No dither.
AIFF 24-bit and AIFC `sowt` 24-bit keep the same integer samples.

The 4-minute timing files are the first 240 seconds of the same WAV, written as
24-bit WAV and 24-bit AIFF. The source is longer than 4 minutes, so it was not
looped.

Analysis used the library `TrackAnalyzer` queue on an in-memory database.
Load time is `DjEngine.load` until the call returns and the deck reports loaded.

## Tolerance

Decided before the run:

- playable check must match
- duration within 1 ms
- waveform point count identical
- BPM within 0.05
- first beat within 5 ms
- peak and loudness within 1e-4

## Equivalence

| File | Peak | Loudness RMS | BPM | First beat ms | Waveform points | Duration ms | Playable |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| WAV 24-bit | 1.0 | 0.43662938 | 128.0 | 73 | 9000 | 60000 | ok |
| AIFF 16-bit | 1.0 | 0.43662938 | 128.0 | 73 | 9000 | 60000 | ok |
| AIFF 24-bit | 1.0 | 0.43662944 | 128.0 | 73 | 9000 | 60000 | ok |
| AIFC sowt 24-bit | 1.0 | 0.43662944 | 128.0 | 73 | 9000 | 60000 | ok |

AIFF 16-bit matches the WAV on every reported field. WAV analysis goes through
MediaCodec, which delivered the same loudness as the 16-bit AIFF.

AIFF 24-bit and `sowt` 24-bit match BPM, first beat, waveform length, duration,
peak, and playable check. Loudness differs from the WAV by 0.00000006, inside
the 1e-4 tolerance. The cause is decoder precision: MediaCodec analysis of the
WAV used 16-bit PCM, while the native AIFF path kept the 24-bit samples.

## Native sample compare

First 10 seconds, host build of the same decoders the engine uses: dr_wav for
WAV, `AiffDecoder` for AIFF. 441000 frames, 882000 samples.

| Compare | Mismatches | Max difference |
| --- | ---: | ---: |
| WAV 24-bit vs AIFF 24-bit | 0 | 0 |
| WAV 24-bit vs AIFC sowt 24-bit | 0 | 0 |
| WAV 24-bit vs AIFF 16-bit | 875469 | 3.03983688e-05 |

The 16-bit difference is the high-16-bit conversion of the 24-bit source. One
16-bit step is 1/32768 = 3.0517578e-05.

## Timing

4-minute stereo 24-bit 44.1 kHz. Three runs. Times are milliseconds.

| | WAV min | WAV median | WAV max | AIFF min | AIFF median | AIFF max | AIFF/WAV median |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Analysis to status OK | 26347 | 26354 | 27043 | 14243 | 14258 | 14297 | 0.541 |
| Load call to ready | 3292 | 3295 | 3296 | 3404 | 3421 | 3431 | 1.038 |

Analysis runs: WAV 27043, 26354, 26347. AIFF 14243, 14297, 14258.
Load runs: WAV 3296, 3292, 3295. AIFF 3431, 3404, 3421.

AIFF analysis was faster than WAV, so no decoder change was made. AIFF load was
126 ms slower at the median, ratio 1.038.

## Builds

- `testDebugUnitTest`: 81 tests, 0 failed, 0 skipped
- `assembleDebug`, `assembleRelease`, `assembleDebugAndroidTest`: succeeded
- `assembleRelease` wrote `app-release-unsigned.apk`
- Instrumented tests: 8, 0 failed, 0 skipped, 223.435 s

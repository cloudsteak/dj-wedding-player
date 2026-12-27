# Emergency loop

If a playing deck can no longer read its file, playback does not stop. The deck
keeps going on a 4-bar loop of audio it already played, so another track can be
loaded.

## Detection

The decode worker treats a short read or seek failure before the declared end as
an error. A short read at the declared end is normal EOF and still stops the
deck. After one reopen retry, the worker sets a lock-free source-lost flag and
logs once. The audio thread only reads that flag.

A deleted file that is still open stays readable on Android through the held
descriptor. The failure this path handles is a read or decode error.

## History

`ChunkCache` holds about 13.6 s of LRU native PCM and drops older chunks, so it
is not used as the loop source. Each deck keeps a 24 s ring of engine-rate
stereo float audio, allocated at load: 1,152,000 frames, 9,216,000 bytes at
48 kHz. 24 s covers 4 bars down to 40 BPM.

## Loop

Loop length is 16 beats of source audio at the track BPM, or 120 BPM if BPM is
missing, rounded to the nearest sample. The window ends at the playhead when the
source is lost. If less history exists, the deck loops what it has. If history
is empty, the last sample fades out in 50 ms.

Entry and the loop wrap use an 8 ms equal-power crossfade. Tempo, keylock, EQ,
filter, trim, fader and the master limiter stay on the normal path. Seek, cue
jump, hot cue, beat jump and loop controls are ignored until another track is
loaded.

Debug and androidTest builds can inject a read failure with
`DjEngine.debugInjectReadFailure`. Release builds ignore that call.

The tablet test uses `androidTest/assets/loopclick.wav`, a 12 s 120 BPM click
track, because the existing `good.mp3` fixture is too quiet for a meter check.

## Logging

One cache log line when the source is marked lost. The worker does not retry
after that.

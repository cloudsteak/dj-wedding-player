# Analysis validation

A track is playable only when the same native decoder the engine uses at load
(`StreamingDecoder`: dr_libs, or the Android MediaCodec AAC path) can decode the
whole file.

The check runs at analysis time, not at load and not during playback:

- the decoder must open
- at least one frame must decode
- decoder open or read failure marks the file damaged
- a decoder error reported during the full-file read marks the file damaged
- if the container declares a duration, the decoded length must not be shorter
  than that duration by more than `max(1 s, 2%)`
- an MP3 whose last frame is cut off is damaged even when the decoder shortens
  its own declared duration

Kotlin MediaCodec analysis still measures waveform, beat grid, loudness and key.
A file that MediaCodec can read but the native load decoder cannot is damaged.

Library status is `pending`, `ok`, or `damaged`, stored in Room. Existing tracks
migrate to `pending` and are re-checked by the analysis queue. A failed analysis
becomes `damaged` and is not retried until the file size or modified time
changes. Only `ok` tracks can be loaded onto a deck. A later load failure leaves
the deck unchanged and shows one error.

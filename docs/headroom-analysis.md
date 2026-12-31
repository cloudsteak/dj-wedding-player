# Headroom analysis

Temporary peak probes (`HEADROOM_TMP`) ran on tablet HGR3N0MT. Each solo pass played 12 s from 15 s into the file, keylock on, EQ flat (0/0/0 dB), filter off, fader 1, master 1, xfader center. A second solo pass used trim 1.3. Mix played the first two tracks together for 10 s. Peaks are the maximum absolute sample. dBFS is `20 * log10(peak)`.

Stages:

1. Decoder: native-rate PCM written into the chunk cache.
2. After resample / keylock: `readRun` output and Signalsmith stretch output.
3. After EQ + filter in `applyFx`, before trim.
4. After trim (`gain * fader`).
5. Summed output in `renderInterleaved` before the ±1 clamp.

These windows are not the whole file, so a later chorus could be higher. They are enough to see which stage first exceeds 1.0.

## Armin Van Buuren, Tempo Giusto — Mr. Navigator.wav

| Stage | Max sample (trim 1.0) | dBFS |
| --- | ---: | ---: |
| Decoder | 1.000000 | 0.00 |
| After resample / keylock | 0.980965 | −0.17 |
| After EQ + filter (flat) | 1.151085 | +1.22 |
| After trim | 1.151085 | +1.22 |
| Mix / clamp input (solo) | 1.151085 | +1.22 |

Trim 1.3 on the same window: EQ 1.399955 (+2.92 dBFS), after trim 1.819941 (+5.20 dBFS).

## Britney Spears — You drive me crazy (vinyl brake).wav

| Stage | Max sample (trim 1.0) | dBFS |
| --- | ---: | ---: |
| Decoder | 0.945190 | −0.49 |
| After resample / keylock | 0.937821 | −0.56 |
| After EQ + filter (flat) | 1.235361 | +1.84 |
| After trim | 1.235361 | +1.84 |
| Mix / clamp input (solo) | 1.235361 | +1.84 |

The earlier meter reading 1.2353 matches this post-EQ peak. Trim 1.3: after trim 1.527174 (+3.68 dBFS).

## Argy, Alok, Adam Beyer — Keep Up.wav

| Stage | Max sample (trim 1.0) | dBFS |
| --- | ---: | ---: |
| Decoder | 1.000000 | 0.00 |
| After resample / keylock | 1.000000 | 0.00 |
| After EQ + filter (flat) | 1.585804 | +4.00 |
| After trim | 1.585804 | +4.00 |
| Mix / clamp input (solo) | 1.585804 | +4.00 |

Trim 1.3: after trim 2.023223 (+6.12 dBFS).

## Block & Crown — Funky Town.wav

| Stage | Max sample (trim 1.0) | dBFS |
| --- | ---: | ---: |
| Decoder | 1.000000 | 0.00 |
| After resample / keylock | 1.000001 | 0.00 |
| After EQ + filter (flat) | 1.792878 | +5.07 |
| After trim | 1.792878 | +5.07 |
| Mix / clamp input (solo) | 1.792878 | +5.07 |

Trim 1.3: after trim 2.296230 (+7.22 dBFS).

## Armin van Buuren, Sharon Den Adel, Ben Hemsley — In And Out.wav

| Stage | Max sample (trim 1.0) | dBFS |
| --- | ---: | ---: |
| Decoder | 1.000000 | 0.00 |
| After resample / keylock | 1.000000 | 0.00 |
| After EQ + filter (flat) | 1.416622 | +3.03 |
| After trim | 1.416622 | +3.03 |
| Mix / clamp input (solo) | 1.416622 | +3.03 |

Trim 1.3: after trim 1.770517 (+4.96 dBFS).

## Both decks playing

Mr. Navigator + You drive me crazy, trim 1.0, xfader center (both decks at unity):

| Stage | Max sample | dBFS |
| --- | ---: | ---: |
| Decoder | 1.000000 | 0.00 |
| After resample / keylock | 0.980965 | −0.17 |
| After EQ + filter (flat) | 1.151085 | +1.22 |
| After trim | 1.151085 | +1.22 |
| Summed output before clamp | 1.591181 | +4.03 |

The mix is louder than either deck alone, as expected when two already-hot signals add.

## Conclusion

The decoder is not the source. File peaks sit at or below 0 dBFS. Resample and keylock stay at or below about 0 dBFS (Funky Town 1.000001 is interpolation noise).

The first overshoot is **flat EQ + filter** in `applyFx`. With every band at 0 dB the three-way split (`eqLo` / mid band-pass / `eqHi`) is summed back:

```
l = loL * eqLowG + midL * eqMidG + hiL * eqHighG
```

That reconstruction is not transparent. Overlap at the crossovers adds energy, so a full-scale kick comes out between +1.2 dBFS and +5.1 dBFS on these five tracks. Trim then multiplies that already-hot signal (trim 1.3 is another +2.3 dB). Two decks summing makes it worse. `renderInterleaved` hard-clips anything above 1.0, which is the audible distortion.

A trim ceiling based on the file peak would not fix this: the file can be legal while the EQ output is not.

## Cheapest correct fix (not implemented)

1. **Make flat EQ unity.** Redesign the three bands so they sum to the input when all gains are 1 (complementary / allpass crossover, or a single residual band). That removes the solo-deck overshoot at default EQ. This is the correct fix for the measured bug.
2. **Master safety, still needed after (1).** Two decks at unity can still sum above 1.0. A cheap peak limiter on the master bus (lookahead of a few milliseconds, or at least a soft clip) is the right place, because that is where the signals add. Soft clip alone on the master is cheaper than a full limiter and still better than the current hard clamp, but a limiter keeps level more honestly.
3. **Do not rely on trim-by-file-peak.** Auto gain already moves trim; it cannot see post-EQ overs.

Until (1) lands, a master limiter would at least stop the hard clip, including the current flat-EQ overshoot. The instrumentation used for this note has been removed from the tree.

## After the EQ bypass / Linkwitz-Riley change

Same tablet HGR3N0MT, same five tracks, same 12 s windows from 15 s, keylock on, filter off, trim 1, fader 1. Temporary probes were removed afterwards.

The deck filter at 0 stayed identity: after-EQ and after-filter peaks matched on every pass.

Centered EQ (all three bands within 0.05 dB of 0 dB) is a true bypass. Those peaks match the earlier post-keylock stage, not always the decoder: Mr. Navigator and You drive me crazy are already below the decoder peak after keylock.

| Track | Decoder | Bypass after EQ | Active, all gains unity | Low +6 dB | Mid +6 dB | High +6 dB | Old flat EQ |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Mr. Navigator | 1.000000 | 0.980965 | 1.184603 | 1.184688 | 1.788160 | 1.953937 | 1.151085 |
| You drive me crazy | 0.945190 | 0.937821 | 1.276596 | 1.712803 | 1.816487 | 1.701896 | 1.235361 |
| Keep Up | 1.000000 | 1.000000 | 1.622257 | 2.329375 | 2.558031 | 2.373337 | 1.585804 |
| Funky Town | 1.000000 | 1.000001 | 1.790983 | 2.086704 | 2.730222 | 2.338522 | 1.792878 |
| In And Out | 1.000000 | 1.000000 | 1.446081 | 2.002195 | 2.303806 | 1.985366 | 1.416622 |

Default 12 o'clock playback no longer adds the old reconstruction overshoot. The active path with every gain at unity still overshoots in the time domain (1.185 to 1.791) because the Linkwitz-Riley / allpass split is magnitude-flat but not phase-flat. A master limiter is still needed for that case and for two-deck sums.

## Peak-aware auto gain

Tablet HGR3N0MT. Analysis now stores the whole-track sample peak from the existing MediaCodec decode (max absolute channel sample, not the mono mix). A 4× Catmull-Rom inter-sample peak was measured and dropped: Keep Up decode went from 14150 ms to 21173 ms, and the 3:39 radio edit from 18842 ms to 28284 ms.

Remeasured 2026-12-26 on the same tablet, peak observe off then on: Keep Up decode 15377 ms → 17179 ms, radio edit 20889 ms → 23901 ms. The extra work is one abs/max per decoded channel sample.

Auto gain uses the stored loudness trim, then `MixMath.peakAwareTrim`. Ceiling is −1 dBFS (0.8913). If the stored peak at trim 1 already exceeds that ceiling, trim may fall only as far as 0 dBFS. A track with no stored peak is not boosted (trim ≤ 1.0) until analysis writes the peak. `LOUDNESS_VERSION` is 3 and Room is version 6.

Baby One More Time below is `Britney Spears-Baby one more time (radio edit).wav`.

| Track | Whole-track peak | Loudness trim | Final trim | Peak × trim | Boost capped |
| --- | ---: | ---: | ---: | ---: | --- |
| Mr. Navigator | 1.000000 | 0.512950 | 0.512950 | 0.512950 | no |
| You drive me crazy | 1.000000 | 1.006784 | 1.000000 | 1.000000 | yes |
| Keep Up | 1.000000 | 0.506208 | 0.506208 | 0.506208 | no |
| Funky Town | 1.000000 | 0.530818 | 0.530818 | 0.530818 | no |
| In And Out | 1.000000 | 0.648883 | 0.648883 | 0.648883 | no |
| Baby One More Time | 1.000000 | 1.110030 | 1.000000 | 1.000000 | yes |

You drive me crazy and Baby One More Time already sit above −1 dBFS at trim 1, so the 0 dBFS rule applies and the resulting peak is 1.0 rather than 0.8913.

Playback, same 12 s window from 15 s, keylock on, EQ centered, filter off, fader 1, auto-gain trim:

| Track | Trim | Post-trim peak |
| --- | ---: | ---: |
| Keep Up | 0.506208 | 0.506208 |
| Baby One More Time | 1.000000 | 1.000000 |

Baby One More Time read 1.0000002, the same float noise as the earlier decoder peak of 1.000001. Temporary probes were removed afterwards. EQ off-center and two-deck sums can still exceed 1.0; this change only keeps the auto-gain trim from boosting the track itself over full scale.

## Native peak for auto gain

The MediaCodec analysis peak cannot exceed 1.0. Auto gain now uses the native load-time scan instead. `scanWaveform` already walks the whole file (`pos < dec.totalFrames`) at the file's own sample rate, before the chunk-cache resample to 48 kHz. That existing whole-track value is used. No second decode was added. Playback still resamples in `readRun`; the tablet measurement below is the check that the post-trim peak stays inside full scale.

The stored analysis peak column is kept. MediaCodec PCM16 cannot report a peak above 1.0, so that stored value is not trusted for boost. Until this load's native peak is known, trim stays ≤ 1.0. After native load, the scan peak is written to the library, trim is recomputed with `peakAwareTrim`, and deck trim / `peakCapped` update. Later analysis does not overwrite a peak that is already stored.

The no-clip cap is 0.9999 instead of 1.0, so `peak * trim` stays strictly ≤ 1.0 in float. Boosts still stop at −1 dBFS (0.8913).

Tablet HGR3N0MT, 2026-12-26. Native peak is the whole-track scan. Resulting peak is native peak × final trim.

| Track | MediaCodec peak | Native peak | Loudness trim | Final trim | Resulting peak |
| --- | ---: | ---: | ---: | ---: | ---: |
| Mr. Navigator | 1.000000 | 1.000000 | 0.512950 | 0.512950 | 0.512950 |
| You drive me crazy | 1.000000 | 1.000000 | 1.006784 | 0.999900 | 0.999900 |
| Keep Up | 1.000000 | 1.000000 | 0.506208 | 0.506208 | 0.506208 |
| Funky Town | 1.000000 | 1.000000 | 0.530818 | 0.530818 | 0.530818 |
| In And Out | 1.000000 | 1.000000 | 0.648883 | 0.648883 | 0.648883 |
| Baby One More Time | 1.000000 | 1.000000 | 1.110030 | 0.999900 | 0.999900 |

On these six files the native whole-track peak is 1.0, the same ceiling MediaCodec already reported. The earlier 1.0006 / 1.2353 / 1.43 readings were not this scan.

Playback of the whole file, auto gain on, EQ centered, keylock on, filter off:

| Track | Trim | Post-trim peak |
| --- | ---: | ---: |
| Keep Up | 0.506208 | 0.5062091 |
| Baby One More Time | 0.999900 | 0.9999014 |

Load time for `Block & Crown-Beggin'.wav` (4:21, the closest tablet file to 4 minutes): 3600 ms before, 3537 ms after. The native scan was already whole-track, so load cost did not grow.

Room schemas were not exported before this change. Export is now on, and `app/schemas/.../6.json` is written. The installed release APK already contained the 5→6 `ADD COLUMN peak` migration, and that package is not debuggable, so the live 5→6 step was checked on the debug app: a v5 debug build imported 22 tablet tracks, then the current debug build was installed with `adb install -r`. After migration the database was version 6, still 22 tracks, and every `peak` was null. The release library UI showed 49 tracks before the check. An unsigned release APK cannot replace the signed install (`INSTALL_PARSE_FAILED_NO_CERTIFICATES`). Temporary probes were removed afterwards.

## Master look-ahead limiter

`renderInterleaved` now runs a stereo-linked look-ahead peak limiter before the ±1 safety clamp. Ceiling is 0.9999. Look-ahead is 1.5 ms (72 samples at 48 kHz). Gain reduction uses the maximum absolute sample of both channels in that window. Attack is a constant ramp that reaches the needed gain by the time the peak leaves the delay line. Release is linear and returns to gain 1.0 in 100 ms. Below the ceiling the gain stays exactly 1.0 and the delayed samples pass through unchanged. USB 4-channel split uses the same limiter on each stereo pair, because those outputs had the same hard clamp. There is no separate headphone cue bus; jack and Bluetooth are output routes of this master path. Deck meters stay pre-limiter. Playhead sync is unchanged; the added delay is 1.5 ms, inside the 35 ms settle window.

Host test at 48 kHz: a 0.9 sine and random signal below the ceiling came out bit-exact after the 72-sample delay, gain 1.0. A 1.8× ceiling sine peaked at 0.99989998. A 0.2→1.8 step peaked at 0.99989998. Full-scale square and noise bursts stayed finite and peaked at 0.99989998. After a 50 ms burst at 1.8, gain returned to 1.0 in 44.438 ms. On a sine above the ceiling, the largest output step divided by the input step was 0.982722. A left-only peak applied gain 0.55550003 to both channels.

Tablet HGR3N0MT, same five tracks, 12 s from 15 s, keylock on, filter off, fader 1, master 1. EQ +6 means all three bands at +6 dB, trim 1. The mix is Mr. Navigator + You drive me crazy, EQ centered, trim 1, xfader center. Default is EQ centered, auto-gain trim, one deck. Gain reduction is `−20 log10(min gain)`. Temporary probes were removed afterwards.

| Case | Master peak | Max gain reduction |
| --- | ---: | ---: |
| Mr. Navigator, EQ +6 | 0.999900 | 7.472 dB |
| You drive me crazy, EQ +6 | 0.999900 | 8.122 dB |
| Keep Up, EQ +6 | 0.999900 | 10.203 dB |
| Funky Town, EQ +6 | 0.999900 | 11.063 dB |
| In And Out, EQ +6 | 0.999900 | 9.205 dB |
| Two-deck mix, EQ centered | 0.999900 | 4.028 dB |
| Mr. Navigator, default | 0.503186 | 0.000 dB |
| You drive me crazy, default | 0.937727 | 0.000 dB |
| Keep Up, default | 0.506208 | 0.000 dB |
| Funky Town, default | 0.530818 | 0.000 dB |
| In And Out, default | 0.648883 | 0.000 dB |

Audio callback time on Keep Up, EQ centered, trim 1, 4 s after a 500 ms settle: 673.576 µs average / 2030.469 µs max before the limiter (1063 callbacks), 921.828 µs average / 2693.698 µs max after (1062 callbacks). The average rose by 248.252 µs.

## Limiter callback budget

Tablet HGR3N0MT, debug package. The release APK is unsigned (`INSTALL_PARSE_FAILED_NO_CERTIFICATES`) and was not installed. Native code is already `-O2` in both debug and release. Oboe opened 48000 Hz, buffer 384 frames (8000 µs), burst 192 frames. Callbacks arrived in 64 to 192 frames; the usual callback was 192 frames, 4000 µs. USB 4-channel mode stops Oboe. This Android app has no USB AudioTrack sink wired, so USB buffer size and period were not available.

The old limiter scanned the 72-sample look-ahead window on every sample. The new limiter keeps the same gain law and uses a fixed monotonic deque for that window minimum, plus a quiet-block copy when the delay line and the incoming block are both under the ceiling and gain is 1. Host output stayed bit-identical to the old implementation.

Same method as the earlier callback measurement: Keep Up, 4 s after a 500 ms settle. Worst case is Keep Up on both decks, all EQ bands at +6 dB, trim 1, xfader center. Percent is of the 4000 µs callback period. Temporary probes were removed afterwards.

| Case | Before avg / max / p99 µs | Before % of 4000 µs | After avg / max / p99 µs | After % of 4000 µs |
| --- | ---: | ---: | ---: | ---: |
| One deck | 950.513 / 3052.396 / 1787.865 | 23.8 / 76.3 / 44.7 | 888.566 / 2159.011 / 1710.989 | 22.2 / 54.0 / 42.8 |
| Two decks, EQ +6 | 1842.554 / 4602.448 / 3795.886 | 46.1 / 115.1 / 94.9 | 1831.452 / 3574.948 / 3269.791 | 45.8 / 89.4 / 81.7 |
| Limiter bypassed, one deck | 719.026 / 2003.698 / 1687.032 | 18.0 / 50.1 / 42.2 | 918.523 / 2086.302 / 1824.479 | 23.0 / 52.2 / 45.6 |
| Limiter bypassed, two decks EQ +6 | 1781.033 / 3957.188 / 3665.469 | 44.5 / 98.9 / 91.6 | 1789.493 / 3864.791 / 3631.875 | 44.7 / 96.6 / 90.8 |

Oboe xrun count over 3 minutes of the two-deck EQ +6 case: 0 before, 0 after. The worst-case maximum before the change, 4602 µs, was above the 4000 µs callback period and below the 8000 µs buffer. After the change the worst-case maximum was 3575 µs.

## Optimized native callback cost

Tablet HGR3N0MT. Debug `dj_engine` was already `-O2`. Debug C libraries had no `-O`. Release is `RelWithDebInfo` with `-O2 -g -DNDEBUG`. The local measurement APK kept the debug package and debug keystore, and temporarily set native `CMAKE_BUILD_TYPE=RelWithDebInfo`. Real release signing was unchanged. Each case ran 30 s after a 2 s settle, three times. Percent is of the 4000 µs callback period. Temporary timers and switches were removed afterwards.

First optimized-build pass, before the history/limiter change. Worst-case max was 6467.657 µs. Two-deck history cost was 140.628 µs average. One-deck limiter cost was 120.181 µs average. Those crossed the 60% / 100 µs thresholds.

| Case | Avg min / median / max µs | Median avg % | Median p99 µs / % | Median max µs / % |
| --- | ---: | ---: | ---: | ---: |
| (a) one deck Keep Up | 942.842 / 1029.612 / 1064.512 | 25.7 | 2766.927 / 69.2 | 3854.479 / 96.4 |
| (b) two decks, EQ +6 | 1905.864 / 1915.240 / 1939.475 | 47.9 | 3621.562 / 90.5 | 5615.625 / 140.4 |
| (c) one deck emergency loop | 919.967 / 1005.661 / 1035.848 | 25.1 | 2822.552 / 70.6 | 3768.125 / 94.2 |
| (a) history off | 962.974 / 967.791 / 1017.573 | 24.2 | 2680.885 / 67.0 | 3849.271 / 96.2 |
| (b) history off | 1831.770 / 1855.986 / 1858.628 | 46.4 | 3938.438 / 98.5 | 4897.760 / 122.4 |
| (c) history off | 927.414 / 974.280 / 1019.442 | 24.4 | 2641.406 / 66.0 | 3914.427 / 97.9 |
| (a) limiter off | 929.948 / 991.078 / 1021.428 | 24.8 | 2660.312 / 66.5 | 3885.885 / 97.1 |
| (b) limiter off | 1868.507 / 1905.306 / 1913.753 | 47.6 | 3773.281 / 94.3 | 5903.282 / 147.6 |
| (c) limiter off | 1010.339 / 1011.237 / 1028.326 | 25.3 | 2808.385 / 70.2 | 3747.447 / 93.7 |

After the change, two-deck history cost was 59.254 µs and one-deck limiter cost was 38.534 µs. Worst-case max stayed 6332.031 µs, and the same spikes remained with history or limiter off. Oboe xrun count over 5 minutes of case (b): 34 before the change, 49 after. Host limiter output stayed bit-identical to the old implementation. `pushBlock` matched per-sample history writes.

## Two-deck Oboe xruns

Tablet HGR3N0MT, RelWithDebInfo native flags (`-O2 -g -DNDEBUG`). Worst case is Keep Up on both decks, all EQ bands at +6 dB, keylock on, 5 minutes after a 2 s settle, seeking back to 15 s near EOF. `getXRunCount` is the cumulative AAudio count of the current stream. Each `DjEngine` open starts a new stream at 0. A stream restart closes the old stream and opens a new one, so the counter starts at 0 again. The earlier 3-minute limiter check was a fresh stream and stayed at 0. The later 5-minute logs were `before=26 after=60 delta=34` and `before=32 after=81 delta=49`, taken at the end of the long callback-case suite on the same stream. Fresh 5-minute runs of the limiter-task tree (`df05640`) were 33 and 38 xruns, with callback max 28614.375 µs and 34724.323 µs. Fresh 5-minute runs of the current tree before the buffer change were 5 and 4 xruns.

The stream is AAudio, Shared, LowLatency, mmap false, 48000 Hz, burst 192, default buffer 384, capacity 1536, usage Media, content Music. Exclusive open fails. The buffer was not tuned at runtime before this change. The callback thread is `SCHED_FIFO | SCHED_RESET_ON_FORK` priority 2 and runs on CPUs 0 through 7. During a 30 s worst-case run Thermal Status was 0, thermal zone 0 was 37.0 C, cpu0 was 1.9008 GHz, and cpu4/6/7 were 2.4 GHz.

Temporary per-section timers, later removed, on a 30 s worst-case window: callback avg 1050.351 µs, p99 3292.448 µs, max 5433.958 µs. Deck 0 avg/p99/max 505.399 / 1648.958 / 3150.312 µs. Deck 1 501.937 / 1846.459 / 3291.510 µs. EQ/filter 163.258 / 549.115 / 1126.509 µs. Trim/meters 12.869 / 34.688 / 421.406 µs. Mix 6.559 / 17.552 / 438.385 µs. Limiter 29.703 / 110.105 / 546.875 µs. History 43.420 / 128.698 / 495.885 µs. Stretch deck 0 368.855 / 1339.635 / 2509.010 µs. Stretch deck 1 372.025 / 1529.166 / 2807.708 µs. The 20 slowest callbacks were stretch spikes on one or both decks. Keylock stays on the Signalsmith stretcher even at tempo 100%. `presetCheaper` uses block 4800 samples and interval 1920 samples, with split computation. Keylock off uses the resample path: 30 s avg 605.385 µs, max 1969.792 µs, and two 5-minute runs with 0 xruns.

| Buffer | Frames | Added latency | 5-minute xruns |
| --- | ---: | ---: | --- |
| 2 bursts | 384 | 0 ms | 5, 4 |
| 3 bursts | 576 | 4 ms | 4, 6 |
| 4 bursts | 768 | 8 ms | 2, 2 |
| Adaptive 2 to 4 | 384 then 768 | up to 8 ms | 6, 4 |
| 8 bursts | 1536 | 24 ms | 0, 0 with temporary timers |
| Production 8-burst fix | 1536 | 24 ms | 1, 1 |

Uncapped 8-burst timer runs saw callback max 28824.323 µs and 27747.813 µs, and start-to-start gaps 28891.459 µs and 27853.177 µs. Seven bursts would be 28.0 ms and would not cover that stall. After open, the engine now sets the buffer to min(capacity, 8 bursts) and never lowers it. On this tablet that is 1536 frames, 32 ms, +24 ms versus the old 384-frame buffer. Two uninstrumented 5-minute runs of that fix each had 1 xrun. Capacity is already 1536, so the buffer cannot go higher on this stream.

Time-stretch worker note, not implemented: a non-real-time thread could render Signalsmith output into a per-deck ring and let the callback copy ready frames. A ring of one stretch block is 4800 frames, 100 ms at 48 kHz. Tempo, pitch, seek, and sync would reach the speakers one ring later, and a jump would have to flush or crossfade the ring. That extra delay is larger than the 24 ms buffer increase.

Temporary probes and the debug RelWithDebInfo override were removed afterwards. The measurement worktree was unregistered from git; the leftover directory stayed locked by another process.

## Keylock bypass and buffer retune

Tablet HGR3N0MT. Callback times used a temporary RelWithDebInfo debug native build, Keep Up, EQ +6, keylock on, 30 s after a 2 s settle. Percent is of the 4000 µs callback period. After the change, tempo 1.0 skips Signalsmith and uses the existing resample path. Pitch shift stays 0.

| Case | Before avg / p99 / max µs | Before % of 4000 | After avg / p99 / max µs | After % of 4000 |
| --- | --- | --- | --- | --- |
| One deck | 830 / 2216 / 3614 | 20.8 / 55.4 / 90.4 | 327 / 817 / 1354 | 8.2 / 20.4 / 33.9 |
| Two decks, tempo 1.0 | 1827 / 3777 / 6186 | 45.7 / 94.4 / 154.7 | 617 / 1409 / 3381 | 15.4 / 35.2 / 84.5 |
| Two decks, one at +3% | 1962 / 3580 / 6095 | 49.1 / 89.5 / 152.4 | 1501 / 3721 / 5231 | 37.5 / 93.0 / 130.8 |

Before the bypass, both decks still ran the stretcher at tempo 1.0. Same-callback stretch >800 µs on both decks was 1010 / 30 s at tempo 1.0 and 1339 / 30 s with one deck at +3%. After the bypass, the +3% mix stretches only the moving deck, so that coincidence count is 0. A both-decks +3% check without a phase change had 1473 coincidences / 30 s, p99 3451 µs, max 5269 µs. Signalsmith has no public split-phase API. Forcing `samplesSinceLast` to half the 1920-sample interval changed 47040 of 48000 output samples (max diff 0.388) and only moved the coincidence count from 1473 to 1410, so the decks were left in the library’s default phase.

Host check: neutral bypass is bit-exact against the rate-1 resample path. A click-track switch 1.0 → 1.03 → 1.0 had alignment error 0.354 ms and click ratio 0.005565. Enter window is 1e-4, leave window is 5e-4, plus a 20 ms hold and a 20 ms equal-power crossfade. `dj_position` still returns `playhead / sampleRate`. Stretch output stays aligned by `outputSeek`. No extra latency compensation was added.

Five minutes of the realistic mix at 8 bursts, uninstrumented except the lock-free gap stat: max start-to-start gap 20776 µs, 2 gaps above 12 ms, 0 gaps above 24 ms, 0 xruns.

| Buffer | Frames | Mix +3% xruns | Both tempo 1.0 xruns |
| --- | ---: | --- | --- |
| 4 bursts | 768 | 2, 1 | 0, 0 |
| 6 bursts | 1152 | 0, 1 | 0, 0 |
| 8 bursts | 1536 | 0, 0 | 0, 0 |

Production stays at min(capacity, 8 bursts). On this tablet that is 1536 frames, +24 ms versus the old 384-frame buffer. A watcher thread raises the buffer by one burst after an xrun and never lowers it, up to capacity. Capacity is already 8 bursts here, so that raise cannot go higher on this stream. Temporary callback timers, the RelWithDebInfo override, and the probe tests were removed afterwards. The lock-free gap counters stay.

## Audio callback RT safety

Tablet HGR3N0MT. Worst case is two decks, keylock on, rates 1.03 and 0.98, EQ moving, limiter on, emergency loop off. Gap and xrun runs used a temporary RelWithDebInfo debug native build. Production buffer stays min(capacity, 8 bursts).

Cache reads on the audio thread now use published atomic chunk pointers. The worker unpublishes a slot and waits until no callback is inside `readRun` before reusing PCM. Miss fade is unchanged. Host interpolation of the full Keep Up wav (6,977,536 frames) was bit-identical between a mutex snapshot and the lock-free publish path. Audio hints go to a 64-slot ring; a full ring drops the oldest hint. The worker polls that ring every 1 ms, so a new hint is seen within 1 ms. Read buffers are sized at load for `kMaxCallbackFrames` 2048 and tempo 2.0: at 48 kHz that is 15,392 frames.

Debug allocation counting, 5 minutes steady: 0. One minute with load/unload, seek, and bypass-to-stretch: 0.

Leaving bypass first measured 37,942 µs max over 20 transitions. The stretcher is now kept warm while bypassed, and only one deck leaves bypass per callback. After that the max was 4,446 µs.

| Buffer | Before xruns | Before max gap µs | Before gap>12 / >24 | After xruns | After max gap µs | After gap>12 / >24 |
| --- | --- | --- | --- | --- | --- | --- |
| 4 bursts | 2, 3 | 22435, 23203 | 4/0, 4/0 | 2, 2 | 22044, 23318 | 4/0, 4/0 |
| 6 bursts | 0, 1 | 22741, 25728 | 4/0, 4/2 | 0, 0 | 23544, 21679 | 4/0, 2/0 |
| 8 bursts | 0, 0 | 22083, 25562 | 4/0, 4/2 | 0, 0 | 23512, 24888 | 4/0, 4/1 |

Temporary RelWithDebInfo, buffer-size setter, leave timers, and the probe test were removed afterwards. The debug/test allocation counter stays out of release.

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

Sample-peak decode time after the change: Keep Up 15937 ms (was 14150 ms), radio edit 21934 ms (was 18842 ms). The extra work is one abs/max per decoded channel sample.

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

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

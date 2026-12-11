# T2 tesztfájlok – encoder delay kalibráció

Mind az öt fájl ugyanaz a jel, más formátumban.

- 44 100 Hz, sztereó, 30 s
- 61 ütés, 125,000 BPM (periódus: 21 168 sample = 480,000 ms)
- **Az első click kezdete: 22 050. sample = 500,000 ms** (ez a valós referencia)
- Ütés: a BeatGridTest szintetikus kickje (50–120 Hz-es lecsengő sweep, ugyanaz a forma, mint a port_beatgrid.py synth()-jében) + egy 4 ms-os 3 kHz-es tick, mindkettő ugyanazon a sample-ön indul. A kick a beatgrid-elemzőnek kell (az 140 Hz alatti sávot figyeli), a tick a lejátszott kimenetben a pontos clickhely megtalálásához.
- v2: az első verzióban csak 3 kHz-es click volt, amit a bass-alapú elemző alig lát. Azt a csomagot ne használd.

| Fájl | Kódolás |
|---|---|
| t2_click_125bpm.wav | PCM 16 bit (referencia) |
| t2_click_125bpm_cbr.mp3 | LAME CBR 192 kbps (LAME/Xing fejléc gapless adattal) |
| t2_click_125bpm_vbr.mp3 | LAME VBR -q 2 (LAME/Xing fejléc gapless adattal) |
| t2_click_125bpm.m4a | AAC 192 kbps (edit list a priminghez) |
| t2_click_125bpm.flac | FLAC (nincs encoder delay) |

Ellenőrzés: az ffmpeg gapless-helyes dekódolásával mind az öt fájlban az első ütés a 22 049–22 050. sample-ön van (eltérés ≤ 0,02 ms). Tehát a gapless metaadat mindegyikben helyes. Ha Androidon valamelyik formátum eltér, az a dekóder/extractor kezelése miatt van, nem a fájl miatt.

Elfogadás (T2): a `firstBeatMs + k·periódus` vonalak közül az 500 ms-hoz legközelebbi vonal, és a lejátszott kimenet első tickje is 500,000 ms ± 2 ms. A nyers `firstBeatMs` a [0, periódus) tartományba esik, ezért ~20 ms; azt nem hasonlítjuk 500-hoz. Formátumok között mind a legközelebbi vonal, mind a lejátszó tick ≤ 2 ms-on belül egyezzen. A kimenetben a tick (mintavételkülönbség) kereshető, a kick az elemzőnek szól.

Futtatás PowerShellben, rákötött tablettel. A `connectedDebugAndroidTest` nem ismeri a `--tests` kapcsolót:

```
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=app.weddingcue.EncoderDelayTest"
```

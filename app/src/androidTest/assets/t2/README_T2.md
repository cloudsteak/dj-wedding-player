# T2 tesztfájlok – encoder delay kalibráció

Mind az öt fájl ugyanaz a jel, más formátumban.

- 44 100 Hz, sztereó, 30 s
- 62 click, 125,000 BPM (periódus: 21 168 sample = 480,000 ms)
- **Az első click kezdete: 22 050. sample = 500,000 ms** (ez a valós referencia)
- Click: 4 ms-os 3 kHz-es lecsengő szinusz, éles indítással

| Fájl | Kódolás |
|---|---|
| t2_click_125bpm.wav | PCM 16 bit (referencia) |
| t2_click_125bpm_cbr.mp3 | LAME CBR 192 kbps (LAME/Xing fejléc gapless adattal) |
| t2_click_125bpm_vbr.mp3 | LAME VBR -q 2 (LAME/Xing fejléc gapless adattal) |
| t2_click_125bpm.m4a | AAC 192 kbps (edit list a priminghez) |
| t2_click_125bpm.flac | FLAC (nincs encoder delay) |

Ellenőrzés: az ffmpeg gapless-helyes dekódolásával mind az öt fájlban az első click a 22 050–22 051. sample-ön van (eltérés ≤ 0,02 ms). Tehát a gapless metaadat mindegyikben helyes. Ha Androidon valamelyik formátum eltér, az a dekóder/extractor kezelése miatt van, nem a fájl miatt.

Elfogadás (T2): az app elemzője (firstBeatMs, illetve a click helye) és az ExoPlayer lejátszása minden formátumon ≤ 2 ms-on belül a 500,000 ms-hoz és egymáshoz képest.

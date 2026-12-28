# Drive import

A Google Drive song is copied onto the tablet before it can be played. The copy
uses Drive REST v3, not the Storage Access Framework.

## Path

1. `DriveClient.listFolder` lists the current folder with
   `GET https://www.googleapis.com/drive/v3/files`.
2. `DriveClient.save` downloads one file with
   `GET https://www.googleapis.com/drive/v3/files/{id}?alt=media`.
   Redirects stay on googleapis or googleusercontent hosts.
   A later resume sends `Range: bytes={already}-` and keeps the bytes only when
   the response is 206.
3. `DriveByteCopy.copyToFile` reads a 256 KB buffer on `Dispatchers.IO` and
   writes `files/drive-cache/{driveFileId}.wav`, `.mp3`, `.aif`, `.aiff`, or `.aifc`. There is no second
   copy and no MediaStore insert.
4. Progress is posted to the main thread at most every 200 ms. The reader does
   not wait for the screen.
5. `DriveClient.finishDownload` calls `LibraryRepository.ensureDriveTrack` and
   `markDownloaded`. The track stays `pending` until analysis finishes.
6. `TrackAnalyzer` runs on `weddingcue-analysis`. It checks the native load
   decoder, then decodes with MediaCodec for waveform, beat, loudness, and peak.
   Status becomes `ok` only after both succeed.

Pause keeps the partial file so the next start can resume. Cancel, a short
stream, and an IO failure delete the partial. A deleted partial is not inserted
into the library.

## Measured on Lenovo Tab M10 Plus, HGR3N0MT

Wi-Fi "Zafir", 5180 MHz, link 325–390 Mbps. The file was
`A-Ha-Take On Me.wav`, Drive id `1VlKZ_iyrTnVU_3eyYyuKrB0GRHliL1-l`,
59,622,826 bytes, 225,326 ms.

Before, the copy used a 16 KB buffer and waited on the main thread after every
read. Copy time was 1,508.150 s, 0.0395 MB/s. Library insert plus the native
playable check and codec open took 0.416 s. MediaCodec decode through the
waveform write took 25.360 s. The database write finished 0.644 s later. The
copy loop was the 25-minute step.

A separate 256 KB read of the same URL, discarding the bytes, took 25.406 s
(2.347 MB/s) and 21.935 s (2.718 MB/s) at 12:48. The same probe later took
13.878 s (4.296 MB/s) and 12.807 s (4.656 MB/s). The best later raw time is
12.807 s, so 15 s is possible on that network and not possible on the earlier
one.

After the copy change, tap to finished cache file:

| Run | Copy | Until loadable |
| --- | ---: | ---: |
| 1 | 12.463 s | 38.406 s |
| 2 | 12.538 s | 39.064 s |
| 3 | 25.789 s | 52.162 s |

Copy min / median / max: 12.463 / 12.538 / 25.789 s. The file stayed `pending`
until analysis and the playable check finished. The progress bar and Stop were
visible during the copy.

A 10,510,119 byte mp3 (`Usher ft Lil Jon, Ludacris-Yeah! 2k24 (Rollbass Edit).mp3`,
262,722 ms) copied in 3.535 s. Its MediaCodec decode ran until 13:58:58.324 and
the database reached `ok` at 13:58:58.920, 100.563 s after the download tap.
Analysis was not changed.

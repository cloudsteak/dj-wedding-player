"""Build AIFF measurement files from a 24-bit stereo WAV.

AIFF 16-bit keeps the high 16 bits of each 24-bit sample. No dither.
AIFF 24-bit and AIFC sowt 24-bit keep the same integer samples.
"""

import struct
import sys
from pathlib import Path


def read_wav_pcm(path: Path):
    data = path.read_bytes()
    if data[0:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise SystemExit(f"not a wav: {path}")
    pos = 12
    fmt = None
    pcm = None
    while pos + 8 <= len(data):
        cid = data[pos : pos + 4]
        size = struct.unpack_from("<I", data, pos + 4)[0]
        body = data[pos + 8 : pos + 8 + size]
        if cid == b"fmt ":
            fmt = body
        elif cid == b"data":
            pcm = body
        pos += 8 + size + (size & 1)
    if fmt is None or pcm is None:
        raise SystemExit("wav missing fmt or data")
    audio_format, channels, sample_rate, _, align, bits = struct.unpack_from("<HHIIHH", fmt, 0)
    if audio_format == 65534:
        bits = struct.unpack_from("<H", fmt, 18)[0]
    if channels != 2 or sample_rate != 44100 or bits != 24 or align != 6:
        raise SystemExit(f"expected stereo 24-bit 44100, got ch={channels} sr={sample_rate} bits={bits}")
    frames = len(pcm) // 6
    return sample_rate, frames, pcm[: frames * 6]


def be16(value: int) -> bytes:
    return struct.pack(">H", value)


def be32(value: int) -> bytes:
    return struct.pack(">I", value)


def rate_44100() -> bytes:
    return bytes([0x40, 0x0E, 0xAC, 0x44, 0, 0, 0, 0, 0, 0])


def chunk(cid: bytes, body: bytes) -> bytes:
    out = cid + be32(len(body)) + body
    if len(body) & 1:
        out += b"\x00"
    return out


def write_aiff(path: Path, frames: int, bits: int, pcm: bytes, form: bytes, compression: bytes | None):
    comm = be16(2) + be32(frames) + be16(bits) + rate_44100()
    if compression is not None:
        comm += compression + b"\x00"
    ssnd = be32(0) + be32(0) + pcm
    payload = chunk(b"COMM", comm) + chunk(b"SSND", ssnd)
    path.write_bytes(b"FORM" + be32(4 + len(payload)) + form + payload)


def write_wav24(path: Path, pcm: bytes):
    fmt = struct.pack("<HHIIHH", 1, 2, 44100, 44100 * 6, 6, 24)
    body = b"WAVE" + b"fmt " + struct.pack("<I", 16) + fmt + b"data" + struct.pack("<I", len(pcm)) + pcm
    path.write_bytes(b"RIFF" + struct.pack("<I", len(body)) + body)


def slice_pcm(pcm: bytes, frames: int) -> bytes:
    need = frames * 6
    if len(pcm) < need:
        raise SystemExit("source shorter than requested slice")
    return pcm[:need]


def to_be24(pcm_le: bytes) -> bytes:
    out = bytearray(len(pcm_le))
    for i in range(0, len(pcm_le), 3):
        out[i] = pcm_le[i + 2]
        out[i + 1] = pcm_le[i + 1]
        out[i + 2] = pcm_le[i]
    return bytes(out)


def to_be16_from_24(pcm_le: bytes) -> bytes:
    out = bytearray((len(pcm_le) // 3) * 2)
    o = 0
    for i in range(0, len(pcm_le), 3):
        out[o] = pcm_le[i + 2]
        out[o + 1] = pcm_le[i + 1]
        o += 2
    return bytes(out)


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: aiff_measure_convert.py source.wav outdir")
    source = Path(sys.argv[1])
    out = Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    _, frames, pcm = read_wav_pcm(source)
    eq_frames = 44100 * 60
    timing_frames = 44100 * 240
    if frames < timing_frames:
        raise SystemExit("source shorter than 240 seconds")

    eq = slice_pcm(pcm, eq_frames)
    write_wav24(out / "eq.wav", eq)
    write_aiff(out / "eq-16.aiff", eq_frames, 16, to_be16_from_24(eq), b"AIFF", None)
    write_aiff(out / "eq-24.aiff", eq_frames, 24, to_be24(eq), b"AIFF", None)
    write_aiff(out / "eq-sowt24.aifc", eq_frames, 24, eq, b"AIFC", b"sowt")

    timing = slice_pcm(pcm, timing_frames)
    write_wav24(out / "timing.wav", timing)
    write_aiff(out / "timing.aiff", timing_frames, 24, to_be24(timing), b"AIFF", None)
    print(f"wrote equivalence 60s and timing 240s from {frames} source frames")


if __name__ == "__main__":
    main()

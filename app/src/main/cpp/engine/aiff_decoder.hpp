#pragma once

// Header-only AIFF / AIFF-C reader. No third-party decoder.
// Integer PCM is scaled by 1 / 2^(bits-1), the same convention as dr_wav.
// 8-bit AIFF samples are signed. 'sowt' is little-endian PCM. 'fl32'/'FL32'
// and 'fl64' are big-endian IEEE floats and are not rescaled.

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

struct AiffDecoder {
  enum class Error { None, NotAiff, BadFormat, Unsupported };

  FILE* file = nullptr;
  unsigned channels = 0;
  unsigned sampleRate = 0;
  uint64_t totalFrames = 0;
  uint64_t declaredFrames = 0;
  uint64_t cursor = 0;
  Error error = Error::None;
  bool readError = false;

  AiffDecoder() = default;
  AiffDecoder(const AiffDecoder&) = delete;
  AiffDecoder& operator=(const AiffDecoder&) = delete;
  ~AiffDecoder() { close(); }

  void close() {
    if (file) {
      std::fclose(file);
      file = nullptr;
    }
    channels = 0;
    sampleRate = 0;
    totalFrames = 0;
    declaredFrames = 0;
    cursor = 0;
    dataStart_ = 0;
    frameBytes_ = 0;
    bytesPerSample_ = 0;
    littleEndian_ = false;
    sampleKind_ = SampleKind::I16;
    error = Error::None;
    readError = false;
  }

  static bool looksLikeAiff(const unsigned char* head, size_t n) {
    if (!head || n < 12) {
      return false;
    }
    if (std::memcmp(head, "FORM", 4) != 0) {
      return false;
    }
    return std::memcmp(head + 8, "AIFF", 4) == 0 || std::memcmp(head + 8, "AIFC", 4) == 0;
  }

  bool open(const char* path) {
    close();
    if (!path || !path[0]) {
      error = Error::BadFormat;
      return false;
    }
    file = std::fopen(path, "rb");
    if (!file) {
      error = Error::BadFormat;
      return false;
    }
    unsigned char head[12]{};
    if (std::fread(head, 1, 12, file) != 12 || !looksLikeAiff(head, 12)) {
      error = Error::NotAiff;
      close();
      error = Error::NotAiff;
      return false;
    }
    const bool aifc = std::memcmp(head + 8, "AIFC", 4) == 0;
    if (!seekAbs(0) || !parseChunks(aifc)) {
      const Error kept = error == Error::None ? Error::BadFormat : error;
      close();
      error = kept;
      return false;
    }
    if (channels == 0 || sampleRate == 0 || totalFrames == 0 || frameBytes_ == 0) {
      close();
      error = Error::BadFormat;
      return false;
    }
    cursor = 0;
    error = Error::None;
    return seek(0);
  }

  uint64_t tell() const { return cursor; }

  bool seek(uint64_t frame) {
    if (!file || frame > totalFrames) {
      return false;
    }
    const long long off = dataStart_ + (long long)frame * (long long)frameBytes_;
    if (!seekAbs(off)) {
      readError = true;
      return false;
    }
    cursor = frame;
    return true;
  }

  // Interleaved float samples, native channel count. Returns frames read.
  uint64_t readInterleaved(float* out, uint64_t frames) {
    if (!file || !out || frames == 0 || channels == 0 || frameBytes_ == 0) {
      return 0;
    }
    if (cursor >= totalFrames) {
      return 0;
    }
    if (frames > totalFrames - cursor) {
      frames = totalFrames - cursor;
    }
    const size_t bytes = (size_t)frames * frameBytes_;
    std::vector<unsigned char> raw(bytes);
    const size_t got = std::fread(raw.data(), 1, bytes, file);
    const uint64_t framesGot = (uint64_t)(got / frameBytes_);
    if (got != bytes) {
      readError = true;
    }
    for (uint64_t i = 0; i < framesGot * channels; ++i) {
      out[i] = decodeSample(raw.data() + (size_t)i * bytesPerSample_);
    }
    cursor += framesGot;
    return framesGot;
  }

 private:
  enum class SampleKind { I8, I16, I24, I32, F32, F64 };

  long long dataStart_ = 0;
  unsigned frameBytes_ = 0;
  unsigned bytesPerSample_ = 0;
  bool littleEndian_ = false;
  SampleKind sampleKind_ = SampleKind::I16;

  bool seekAbs(long long off) {
    if (!file || off < 0) {
      return false;
    }
#if defined(_WIN32)
    return _fseeki64(file, off, SEEK_SET) == 0;
#else
    return fseeko(file, (off_t)off, SEEK_SET) == 0;
#endif
  }

  bool tellAbs(long long* out) {
    if (!file || !out) {
      return false;
    }
#if defined(_WIN32)
    const long long pos = _ftelli64(file);
#else
    const long long pos = (long long)ftello(file);
#endif
    if (pos < 0) {
      return false;
    }
    *out = pos;
    return true;
  }

  bool fileSize(long long* out) {
    long long here = 0;
    if (!tellAbs(&here) || !seekEnd()) {
      return false;
    }
    long long end = 0;
    if (!tellAbs(&end) || !seekAbs(here)) {
      return false;
    }
    *out = end;
    return true;
  }

  bool seekEnd() {
    return file && std::fseek(file, 0, SEEK_END) == 0;
  }

  static uint16_t be16(const unsigned char* p) {
    return (uint16_t)((p[0] << 8) | p[1]);
  }

  static uint32_t be32(const unsigned char* p) {
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) | (uint32_t)p[3];
  }

  static uint32_t le32(const unsigned char* p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
  }

  // 80-bit IEEE 754 extended, as stored in the COMM chunk.
  static bool extendedRate(const unsigned char* b, unsigned* rateOut) {
    const uint16_t expon = be16(b);
    const int sign = (expon & 0x8000) ? -1 : 1;
    const int exp = (int)(expon & 0x7FFF);
    uint64_t mant = 0;
    for (int i = 0; i < 8; ++i) {
      mant = (mant << 8) | b[2 + i];
    }
    if (sign < 0 || exp == 0x7FFF) {
      return false;
    }
    if (exp == 0 && mant == 0) {
      return false;
    }
    const double value = std::ldexp((double)mant, exp - 16383 - 63);
    if (!std::isfinite(value) || value < 1.0 || value > 768000.0) {
      return false;
    }
    const long rounded = std::lround(value);
    if (rounded < 1) {
      return false;
    }
    *rateOut = (unsigned)rounded;
    return true;
  }

  static bool fourccEq(const unsigned char* id, const char* text) {
    return std::memcmp(id, text, 4) == 0;
  }

  bool readExact(void* dst, size_t n) {
    return std::fread(dst, 1, n, file) == n;
  }

  bool parseChunks(bool aifc) {
    long long size = 0;
    if (!fileSize(&size) || size < 12) {
      error = Error::BadFormat;
      return false;
    }
    long long pos = 12;
    bool haveComm = false;
    bool haveSsnd = false;
    unsigned bits = 0;
    unsigned char compression[4] = {'N', 'O', 'N', 'E'};
    long long ssndData = 0;
    uint64_t ssndBytes = 0;
    uint32_t ssndOffset = 0;

    while (pos + 8 <= size) {
      if (!seekAbs(pos)) {
        error = Error::BadFormat;
        return false;
      }
      unsigned char hdr[8]{};
      if (!readExact(hdr, 8)) {
        break;
      }
      const uint32_t chunkSize = be32(hdr + 4);
      const long long dataPos = pos + 8;
      const long long available = size - dataPos;
      const uint32_t usable = available < 0 ? 0
          : (chunkSize > (uint32_t)available ? (uint32_t)available : chunkSize);

      if (fourccEq(hdr, "COMM")) {
        if (!parseComm(dataPos, usable, aifc, &bits, compression)) {
          return false;
        }
        haveComm = true;
      } else if (fourccEq(hdr, "SSND")) {
        if (usable < 8) {
          error = Error::BadFormat;
          return false;
        }
        unsigned char ssnd[8]{};
        if (!seekAbs(dataPos) || !readExact(ssnd, 8)) {
          error = Error::BadFormat;
          return false;
        }
        ssndOffset = be32(ssnd);
        // blockSize is alignment metadata. Sample frames start after offset.
        ssndData = dataPos + 8 + (long long)ssndOffset;
        const uint64_t payload = (uint64_t)usable - 8u;
        ssndBytes = ssndOffset >= payload ? 0 : payload - ssndOffset;
        haveSsnd = true;
      }

      long long next = dataPos + (long long)chunkSize;
      if (chunkSize & 1u) {
        next += 1;
      }
      if (next <= pos) {
        error = Error::BadFormat;
        return false;
      }
      // A truncated last chunk still counts the bytes that are present.
      if (dataPos + (long long)chunkSize > size) {
        break;
      }
      pos = next;
    }

    if (!haveComm || !haveSsnd) {
      error = Error::BadFormat;
      return false;
    }
    if (!configureSamples(aifc, bits, compression)) {
      return false;
    }
    if (ssndData < 0 || ssndData > size) {
      error = Error::BadFormat;
      return false;
    }
    frameBytes_ = channels * bytesPerSample_;
    if (frameBytes_ == 0) {
      error = Error::BadFormat;
      return false;
    }
    const uint64_t present = ssndBytes / frameBytes_;
    // Trust the sample bytes that are actually in the file.
    totalFrames = present;
    dataStart_ = ssndData;
    if (totalFrames == 0) {
      error = Error::BadFormat;
      return false;
    }
    return true;
  }

  bool parseComm(long long dataPos, uint32_t usable, bool aifc, unsigned* bits,
                 unsigned char* compression) {
    const uint32_t need = aifc ? 22u : 18u;
    if (usable < need) {
      error = Error::BadFormat;
      return false;
    }
    unsigned char comm[22]{};
    if (!seekAbs(dataPos) || !readExact(comm, need)) {
      error = Error::BadFormat;
      return false;
    }
    channels = be16(comm);
    declaredFrames = be32(comm + 2);
    *bits = be16(comm + 6);
    if (!extendedRate(comm + 8, &sampleRate)) {
      error = Error::BadFormat;
      return false;
    }
    if (aifc) {
      std::memcpy(compression, comm + 18, 4);
    } else {
      std::memcpy(compression, "NONE", 4);
    }
    if (channels == 0 || channels > 32 || *bits == 0) {
      error = Error::BadFormat;
      return false;
    }
    return true;
  }

  bool configureSamples(bool aifc, unsigned bits, const unsigned char* compression) {
    littleEndian_ = false;
    const bool none = fourccEq(compression, "NONE") || fourccEq(compression, "twos");
    const bool sowt = fourccEq(compression, "sowt");
    const bool fl32 = fourccEq(compression, "fl32") || fourccEq(compression, "FL32");
    const bool fl64 = fourccEq(compression, "fl64") || fourccEq(compression, "FL64");
    if (!aifc && !none) {
      error = Error::Unsupported;
      return false;
    }
    if (none || sowt) {
      littleEndian_ = sowt;
      if (bits == 8) {
        sampleKind_ = SampleKind::I8;
        bytesPerSample_ = 1;
      } else if (bits == 16) {
        sampleKind_ = SampleKind::I16;
        bytesPerSample_ = 2;
      } else if (bits == 24) {
        sampleKind_ = SampleKind::I24;
        bytesPerSample_ = 3;
      } else if (bits == 32) {
        sampleKind_ = SampleKind::I32;
        bytesPerSample_ = 4;
      } else {
        error = Error::Unsupported;
        return false;
      }
      return true;
    }
    if (fl32) {
      sampleKind_ = SampleKind::F32;
      bytesPerSample_ = 4;
      return true;
    }
    if (fl64) {
      sampleKind_ = SampleKind::F64;
      bytesPerSample_ = 8;
      return true;
    }
    error = Error::Unsupported;
    return false;
  }

  float decodeSample(const unsigned char* p) const {
    switch (sampleKind_) {
      case SampleKind::I8: {
        const int v = (int)(int8_t)p[0];
        return (float)v / 128.0f;
      }
      case SampleKind::I16: {
        const uint16_t u = littleEndian_ ? (uint16_t)(p[0] | (p[1] << 8)) : be16(p);
        return (float)(int16_t)u / 32768.0f;
      }
      case SampleKind::I24: {
        int v = 0;
        if (littleEndian_) {
          v = (int)p[0] | ((int)p[1] << 8) | ((int)p[2] << 16);
        } else {
          v = ((int)p[0] << 16) | ((int)p[1] << 8) | (int)p[2];
        }
        if (v & 0x800000) {
          v |= ~0xFFFFFF;
        }
        return (float)v / 8388608.0f;
      }
      case SampleKind::I32: {
        const uint32_t u = littleEndian_ ? le32(p) : be32(p);
        return (float)(int32_t)u / 2147483648.0f;
      }
      case SampleKind::F32: {
        const uint32_t u = be32(p);
        float f = 0;
        std::memcpy(&f, &u, 4);
        return f;
      }
      case SampleKind::F64: {
        uint64_t u = 0;
        for (int i = 0; i < 8; ++i) {
          u = (u << 8) | p[i];
        }
        double d = 0;
        std::memcpy(&d, &u, 8);
        return (float)d;
      }
    }
    return 0;
  }
};

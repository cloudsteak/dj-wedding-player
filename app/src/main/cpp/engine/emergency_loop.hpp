#pragma once

// 4-bar emergency loop. History is engine-rate stereo source audio, allocated
// at load. The audio thread only reads atomics and preallocated buffers.

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

struct EmergencyLoop {
  // 24 s covers 4 bars (16 beats) down to 40 BPM at the engine rate.
  static constexpr double kHistorySeconds = 24.0;
  static constexpr double kCrossfadeSec = 0.008;
  static constexpr double kEmptyFadeSec = 0.050;
  static constexpr int kReasonNone = 0;
  static constexpr int kReasonRead = 1;
  static constexpr int kReasonDecode = 2;
  static constexpr int kReasonInject = 3;

  int sampleRate = 48000;
  int capacity = 0;
  std::vector<float> pcm; // interleaved stereo, preallocated
  int64_t written = 0;    // frames stored since load, capped at capacity
  int writePos = 0;       // next write index in frames

  bool active = false;
  int reason = kReasonNone;
  int64_t loopStart = 0; // engine frames, absolute playhead space
  int64_t loopLen = 0;
  int fadeFrames = 0;
  int enterLeft = 0;
  int emptyFadeLeft = 0;
  int emptyFadeTotal = 0;
  float lastL = 0.0f;
  float lastR = 0.0f;

  void prepare(int sr) {
    sampleRate = sr > 1 ? sr : 48000;
    capacity = (int)std::llround(kHistorySeconds * (double)sampleRate);
    if (capacity < sampleRate) {
      capacity = sampleRate;
    }
    pcm.assign((size_t)capacity * 2, 0.0f);
    resetRuntime();
    written = 0;
    writePos = 0;
  }

  void resetRuntime() {
    active = false;
    reason = kReasonNone;
    loopStart = 0;
    loopLen = 0;
    fadeFrames = 0;
    enterLeft = 0;
    emptyFadeLeft = 0;
    emptyFadeTotal = 0;
    lastL = 0.0f;
    lastR = 0.0f;
  }

  void clear() {
    resetRuntime();
    written = 0;
    writePos = 0;
    if (!pcm.empty()) {
      std::fill(pcm.begin(), pcm.end(), 0.0f);
    }
  }

  int historyFrames() const { return (int)std::min<int64_t>(written, capacity); }

  void push(float l, float r) {
    if (capacity < 1 || pcm.empty()) {
      return;
    }
    if (!std::isfinite(l)) {
      l = 0.0f;
    }
    if (!std::isfinite(r)) {
      r = 0.0f;
    }
    pcm[(size_t)writePos * 2] = l;
    pcm[(size_t)writePos * 2 + 1] = r;
    writePos += 1;
    if (writePos >= capacity) {
      writePos = 0;
    }
    written += 1;
    lastL = l;
    lastR = r;
  }

  void pushBlock(const float* L, const float* R, int n) {
    if (!L || !R || n < 1 || capacity < 1 || pcm.empty()) {
      return;
    }
    bool finite = true;
    for (int i = 0; i < n; ++i) {
      if (!std::isfinite(L[i]) || !std::isfinite(R[i])) {
        finite = false;
        break;
      }
    }
    if (!finite) {
      for (int i = 0; i < n; ++i) {
        push(L[i], R[i]);
      }
      return;
    }
    int src = 0;
    int left = n;
    while (left > 0) {
      const int room = capacity - writePos;
      const int m = left < room ? left : room;
      for (int i = 0; i < m; ++i) {
        pcm[(size_t)(writePos + i) * 2] = L[src + i];
        pcm[(size_t)(writePos + i) * 2 + 1] = R[src + i];
      }
      writePos += m;
      if (writePos >= capacity) {
        writePos = 0;
      }
      written += m;
      src += m;
      left -= m;
    }
    lastL = L[n - 1];
    lastR = R[n - 1];
  }

  // Frame `ago` samples before the newest stored frame. ago=0 is the newest.
  void historyAgo(int ago, float& l, float& r) const {
    const int have = historyFrames();
    if (have < 1 || ago < 0 || ago >= have) {
      l = 0.0f;
      r = 0.0f;
      return;
    }
    int idx = writePos - 1 - ago;
    while (idx < 0) {
      idx += capacity;
    }
    l = pcm[(size_t)idx * 2];
    r = pcm[(size_t)idx * 2 + 1];
  }

  static int64_t loopFramesForBpm(float bpm, int sampleRate) {
    const float use = bpm > 1.0f ? bpm : 120.0f;
    const double frames = 16.0 * 60.0 / (double)use * (double)std::max(1, sampleRate);
    const int64_t n = (int64_t)std::llround(frames);
    return n < 2 ? 2 : n;
  }

  // Enter the loop at the current playhead. History ends at that playhead.
  void enter(double playhead, float bpm, int reasonCode) {
    if (active) {
      return;
    }
    active = true;
    reason = reasonCode > 0 ? reasonCode : kReasonRead;
    fadeFrames = (int)std::llround(kCrossfadeSec * (double)sampleRate);
    if (fadeFrames < 1) {
      fadeFrames = 1;
    }
    const int have = historyFrames();
    if (have < 2) {
      loopLen = 0;
      loopStart = (int64_t)std::llround(playhead);
      emptyFadeTotal = (int)std::llround(kEmptyFadeSec * (double)sampleRate);
      if (emptyFadeTotal < 1) {
        emptyFadeTotal = 1;
      }
      emptyFadeLeft = emptyFadeTotal;
      enterLeft = 0;
      return;
    }
    int64_t want = loopFramesForBpm(bpm, sampleRate);
    if (want > have) {
      want = have;
    }
    loopLen = want;
    const int64_t end = (int64_t)std::llround(playhead);
    loopStart = end - loopLen;
    if (loopStart < 0) {
      loopStart = 0;
      loopLen = std::max<int64_t>(2, end - loopStart);
      if (loopLen > have) {
        loopLen = have;
        loopStart = end - loopLen;
        if (loopStart < 0) {
          loopStart = 0;
        }
      }
    }
    enterLeft = fadeFrames;
    emptyFadeLeft = 0;
  }

  // Read n source frames starting at pos, step 1, wrapping inside the loop.
  // Equal-power crossfade at the wrap and on entry.
  void read(double pos, float* L, float* R, int n) {
    if (!L || !R || n < 1) {
      return;
    }
    if (loopLen < 2) {
      for (int i = 0; i < n; ++i) {
        float g = 0.0f;
        if (emptyFadeLeft > 0 && emptyFadeTotal > 0) {
          g = (float)emptyFadeLeft / (float)emptyFadeTotal;
          emptyFadeLeft -= 1;
        }
        L[i] = lastL * g;
        R[i] = lastR * g;
      }
      return;
    }
    const double a = (double)loopStart;
    const double len = (double)loopLen;
    const double fade = (double)std::min(fadeFrames, (int)(loopLen / 2));
    for (int i = 0; i < n; ++i) {
      double p = pos + (double)i;
      if (p >= a + len) {
        double rel = std::fmod(p - a, len);
        if (rel < 0.0) {
          rel += len;
        }
        p = a + rel;
      } else if (p < a) {
        p = a;
      }
      float l = 0.0f;
      float r = 0.0f;
      sampleAt(p, l, r);
      if (fade >= 1.0 && p >= a + len - fade) {
        const float u = (float)((p - (a + len - fade)) / fade);
        const float wOut = std::cos(u * 1.57079632679f);
        const float wIn = std::sin(u * 1.57079632679f);
        float l2 = 0.0f;
        float r2 = 0.0f;
        sampleAt(p - len, l2, r2);
        l = l * wOut + l2 * wIn;
        r = r * wOut + r2 * wIn;
      }
      if (enterLeft > 0) {
        const float u = 1.0f - (float)enterLeft / (float)std::max(1, fadeFrames);
        const float wIn = std::sin(u * 1.57079632679f);
        const float wOut = std::cos(u * 1.57079632679f);
        l = lastL * wOut + l * wIn;
        r = lastR * wOut + r * wIn;
        enterLeft -= 1;
      }
      if (!std::isfinite(l)) {
        l = 0.0f;
      }
      if (!std::isfinite(r)) {
        r = 0.0f;
      }
      L[i] = l;
      R[i] = r;
      lastL = l;
      lastR = r;
    }
  }

  double wrapPlayhead(double playhead) const {
    if (!active || loopLen < 2) {
      return playhead;
    }
    const double a = (double)loopStart;
    const double b = a + (double)loopLen;
    if (playhead < b) {
      return playhead < a ? a : playhead;
    }
    double rel = std::fmod(playhead - a, (double)loopLen);
    if (rel < 0.0) {
      rel += (double)loopLen;
    }
    return a + rel;
  }

 private:
  void sampleAt(double playhead, float& l, float& r) const {
    // History ends at the playhead captured on enter, then the loop window
    // is the last loopLen frames of that history. Map absolute playhead into
    // that window, then into the ring by age.
    const int have = historyFrames();
    if (have < 1) {
      l = r = 0.0f;
      return;
    }
    const double end = (double)(loopStart + loopLen);
    double age = end - playhead; // 0 at loop end / capture point
    if (age < 0.0) {
      age = 0.0;
    }
    if (age > (double)(have - 1)) {
      age = (double)(have - 1);
    }
    const int i0 = (int)age;
    const int i1 = std::min(i0 + 1, have - 1);
    const float frac = (float)(age - (double)i0);
    float l0, r0, l1, r1;
    historyAgo(i0, l0, r0);
    historyAgo(i1, l1, r1);
    // age grows backward, so interpolate toward the older sample.
    l = l0 * (1.0f - frac) + l1 * frac;
    r = r0 * (1.0f - frac) + r1 * frac;
  }
};

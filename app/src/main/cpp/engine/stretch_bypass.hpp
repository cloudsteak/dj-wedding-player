#pragma once

// Neutral keylock bypass: at tempo 1 and pitch 0 the stretcher is skipped.
// Host tests include this header; it is not part of a separate Android target.

#include <cmath>

struct StretchBypass {
  static constexpr float kEnter = 1.0e-4f;
  static constexpr float kLeave = 5.0e-4f;
  static constexpr double kHoldSec = 0.020;
  static constexpr double kCrossfadeSec = 0.020;

  bool active = false;
  int holdLeft = 0;
  int xfLeft = 0;
  int xfTotal = 0;
  bool xfToBypass = false;

  static bool pitchNeutral(float transpose) {
    return std::fabs(transpose - 1.0f) <= 1.0e-6f;
  }

  static bool nearUnity(float rate, float window) {
    return std::fabs(rate - 1.0f) <= window;
  }

  void reset() {
    active = false;
    holdLeft = 0;
    xfLeft = 0;
    xfTotal = 0;
    xfToBypass = false;
  }

  int holdFrames(int sampleRate) const {
    const int sr = sampleRate > 1 ? sampleRate : 48000;
    int n = (int)std::lround(kHoldSec * (double)sr);
    return n < 1 ? 1 : n;
  }

  int crossfadeFrames(int sampleRate) const {
    const int sr = sampleRate > 1 ? sampleRate : 48000;
    int n = (int)std::lround(kCrossfadeSec * (double)sr);
    return n < 2 ? 2 : n;
  }

  // Returns true when the audible path after this call should be bypass.
  // `wantChange` is set when a crossfade must start.
  bool update(float rate, float transpose, int sampleRate, bool& wantChange) {
    wantChange = false;
    if (holdLeft > 0) {
      return active;
    }
    const bool pitchOk = pitchNeutral(transpose);
    bool next = active;
    if (!active && pitchOk && nearUnity(rate, kEnter)) {
      next = true;
    } else if (active && (!pitchOk || !nearUnity(rate, kLeave))) {
      next = false;
    }
    if (next != active) {
      active = next;
      holdLeft = holdFrames(sampleRate);
      wantChange = true;
    }
    return active;
  }

  void beginCrossfade(int sampleRate, bool toBypass) {
    xfTotal = crossfadeFrames(sampleRate);
    xfLeft = xfTotal;
    xfToBypass = toBypass;
  }

  void tickHold(int frames) {
    if (holdLeft > 0) {
      holdLeft -= frames;
      if (holdLeft < 0) {
        holdLeft = 0;
      }
    }
  }

  // Equal-power gains for the outgoing and incoming paths at fade index i.
  static void equalPower(int i, int total, float& outGain, float& inGain) {
    const float t = total <= 1 ? 1.0f : (float)i / (float)(total - 1);
    const float a = t * 1.57079632679f;
    outGain = std::cos(a);
    inGain = std::sin(a);
  }
};

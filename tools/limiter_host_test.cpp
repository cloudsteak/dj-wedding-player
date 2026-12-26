// Host-side checks for MasterLimiter. Not part of the Android build.
#include "limiter.hpp"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdint>
#include <random>
#include <vector>

// Previous per-sample implementation, kept only for the bit-identical check.
struct OldMasterLimiter {
  static constexpr float kCeiling = 0.9999f;
  static constexpr float kLookaheadSec = 0.0015f;
  static constexpr float kReleaseSec = 0.100f;
  static constexpr int kMaxLookahead = 512;

  void prepare(float sampleRate) {
    sr_ = sampleRate > 1.0f ? sampleRate : 48000.0f;
    lookahead_ = (int)std::lround((double)kLookaheadSec * (double)sr_);
    if (lookahead_ < 1) {
      lookahead_ = 1;
    }
    if (lookahead_ > kMaxLookahead) {
      lookahead_ = kMaxLookahead;
    }
    releaseStep_ = 1.0f / (kReleaseSec * sr_);
    reset();
  }

  void reset() {
    for (int i = 0; i < kMaxLookahead; ++i) {
      delayL_[i] = 0.0f;
      delayR_[i] = 0.0f;
      req_[i] = 1.0f;
    }
    write_ = 0;
    filled_ = 0;
    gain_ = 1.0f;
    attackTarget_ = 1.0f;
    attackStep_ = 0.0f;
  }

  void process(float& l, float& r) {
    if (!std::isfinite(l)) {
      l = 0.0f;
    }
    if (!std::isfinite(r)) {
      r = 0.0f;
    }

    const float peak = std::max(std::fabs(l), std::fabs(r));
    const float req = (peak > kCeiling) ? (kCeiling / peak) : 1.0f;

    if (filled_ < lookahead_) {
      delayL_[write_] = l;
      delayR_[write_] = r;
      req_[write_] = req;
      write_ += 1;
      if (write_ >= lookahead_) {
        write_ = 0;
      }
      filled_ += 1;
      l = 0.0f;
      r = 0.0f;
      return;
    }

    const float outL = delayL_[write_];
    const float outR = delayR_[write_];
    const float outReq = req_[write_];
    delayL_[write_] = l;
    delayR_[write_] = r;
    req_[write_] = req;
    write_ += 1;
    if (write_ >= lookahead_) {
      write_ = 0;
    }

    float windowMin = 1.0f;
    for (int i = 0; i < lookahead_; ++i) {
      windowMin = std::min(windowMin, req_[i]);
    }

    const float need = std::min(windowMin, outReq);
    if (need < 1.0f) {
      if (need < attackTarget_) {
        attackTarget_ = need;
        attackStep_ = (gain_ - attackTarget_) / (float)lookahead_;
        if (attackStep_ < 0.0f) {
          attackStep_ = 0.0f;
        }
      }
      if (gain_ > attackTarget_) {
        gain_ -= attackStep_;
        if (gain_ < attackTarget_) {
          gain_ = attackTarget_;
        }
      }
    } else if (gain_ < 1.0f) {
      attackTarget_ = 1.0f;
      attackStep_ = 0.0f;
      gain_ += releaseStep_;
      if (gain_ >= 1.0f) {
        gain_ = 1.0f;
      }
    }

    if (gain_ > outReq) {
      gain_ = outReq;
    }
    if (gain_ > 1.0f) {
      gain_ = 1.0f;
    }

    if (gain_ < 1.0f) {
      l = outL * gain_;
      r = outR * gain_;
      if (l > kCeiling) {
        l = kCeiling;
      } else if (l < -kCeiling) {
        l = -kCeiling;
      }
      if (r > kCeiling) {
        r = kCeiling;
      } else if (r < -kCeiling) {
        r = -kCeiling;
      }
    } else {
      l = outL;
      r = outR;
    }
  }

 private:
  float sr_ = 48000.0f;
  int lookahead_ = 72;
  float releaseStep_ = 0.0f;
  float delayL_[kMaxLookahead]{};
  float delayR_[kMaxLookahead]{};
  float req_[kMaxLookahead]{};
  int write_ = 0;
  int filled_ = 0;
  float gain_ = 1.0f;
  float attackTarget_ = 1.0f;
  float attackStep_ = 0.0f;
};

namespace {

constexpr float kSr = 48000.0f;
constexpr float kPi = 3.14159265358979323846f;
constexpr float kCeiling = MasterLimiter::kCeiling;

int gFails = 0;

void expect(bool ok, const char* msg) {
  if (!ok) {
    std::printf("FAIL %s\n", msg);
    ++gFails;
  } else {
    std::printf("PASS %s\n", msg);
  }
}

bool finite(float x) { return std::isfinite(x); }

float peakOf(const std::vector<float>& x) {
  float p = 0.0f;
  for (float v : x) {
    p = std::max(p, std::fabs(v));
  }
  return p;
}

float maxStep(const std::vector<float>& x) {
  float step = 0.0f;
  for (size_t i = 1; i < x.size(); ++i) {
    step = std::max(step, std::fabs(x[i] - x[i - 1]));
  }
  return step;
}

void run(MasterLimiter& lim, const std::vector<float>& inL, const std::vector<float>& inR,
         std::vector<float>& outL, std::vector<float>& outR) {
  outL.assign(inL.size(), 0.0f);
  outR.assign(inR.size(), 0.0f);
  for (size_t i = 0; i < inL.size(); ++i) {
    float l = inL[i];
    float r = inR[i];
    lim.process(l, r);
    outL[i] = l;
    outR[i] = r;
  }
}

void runOld(OldMasterLimiter& lim, const std::vector<float>& inL, const std::vector<float>& inR,
            std::vector<float>& outL, std::vector<float>& outR) {
  outL.assign(inL.size(), 0.0f);
  outR.assign(inR.size(), 0.0f);
  for (size_t i = 0; i < inL.size(); ++i) {
    float l = inL[i];
    float r = inR[i];
    lim.process(l, r);
    outL[i] = l;
    outR[i] = r;
  }
}

void runBlock(MasterLimiter& lim, const std::vector<float>& inL, const std::vector<float>& inR,
              std::vector<float>& outL, std::vector<float>& outR, int block) {
  outL = inL;
  outR = inR;
  int i = 0;
  const int n = (int)inL.size();
  while (i < n) {
    const int m = std::min(block, n - i);
    lim.processBlock(outL.data() + i, outR.data() + i, m);
    i += m;
  }
}

bool sameSamples(const std::vector<float>& aL, const std::vector<float>& aR,
                 const std::vector<float>& bL, const std::vector<float>& bR) {
  if (aL.size() != bL.size() || aR.size() != bR.size()) {
    return false;
  }
  for (size_t i = 0; i < aL.size(); ++i) {
    if (aL[i] != bL[i] || aR[i] != bR[i]) {
      return false;
    }
  }
  return true;
}

}  // namespace

int main() {
  MasterLimiter lim;
  lim.prepare(kSr);
  const int delay = lim.lookaheadSamples();
  std::printf("lookahead samples %d (%.3f ms)\n", delay, 1000.0f * (float)delay / kSr);

  // (a) below ceiling: delayed bit-exact copy, gain 1
  {
    const int n = (int)kSr;
    std::vector<float> inL(n), inR(n), outL, outR;
    std::mt19937 rng(1);
    std::uniform_real_distribution<float> dist(-0.9f, 0.9f);
    for (int i = 0; i < n; ++i) {
      inL[i] = 0.9f * std::sin(2.0f * kPi * 1000.0f * (float)i / kSr);
      inR[i] = dist(rng);
    }
    lim.reset();
    run(lim, inL, inR, outL, outR);
    bool exact = true;
    for (int i = 0; i < delay; ++i) {
      if (outL[i] != 0.0f || outR[i] != 0.0f) {
        exact = false;
      }
    }
    for (int i = delay; i < n; ++i) {
      if (outL[i] != inL[i - delay] || outR[i] != inR[i - delay]) {
        exact = false;
        break;
      }
    }
    std::printf("below ceiling gain %.8f peak %.6f\n", lim.gain(), peakOf(outL));
    expect(exact && lim.gain() == 1.0f, "below ceiling delayed bit-exact, gain 1");
  }

  // (b) sine at 1.8x ceiling and a step 0.2 -> 1.8
  {
    const int n = (int)kSr;
    std::vector<float> inL(n), inR(n), outL, outR;
    const float amp = 1.8f * kCeiling;
    for (int i = 0; i < n; ++i) {
      inL[i] = amp * std::sin(2.0f * kPi * 440.0f * (float)i / kSr);
      inR[i] = inL[i];
    }
    lim.reset();
    run(lim, inL, inR, outL, outR);
    const float sinePeak = std::max(peakOf(outL), peakOf(outR));
    std::printf("sine 1.8x peak %.8f\n", sinePeak);
    expect(sinePeak <= kCeiling, "1.8x sine stays at or under ceiling");

    std::vector<float> stepL(n, 0.2f), stepR(n, 0.2f);
    for (int i = n / 2; i < n; ++i) {
      stepL[i] = 1.8f;
      stepR[i] = 1.8f;
    }
    lim.reset();
    run(lim, stepL, stepR, outL, outR);
    const float stepPeak = std::max(peakOf(outL), peakOf(outR));
    std::printf("step 0.2->1.8 peak %.8f\n", stepPeak);
    expect(stepPeak <= kCeiling, "step to 1.8 stays at or under ceiling");
  }

  // (c) full-scale square and noise bursts
  {
    const int n = (int)kSr;
    std::vector<float> inL(n), inR(n), outL, outR;
    for (int i = 0; i < n; ++i) {
      const float s = ((i / 48) % 2 == 0) ? 1.0f : -1.0f;
      inL[i] = s;
      inR[i] = -s;
    }
    lim.reset();
    run(lim, inL, inR, outL, outR);
    bool ok = true;
    float p = 0.0f;
    for (int i = 0; i < n; ++i) {
      if (!finite(outL[i]) || !finite(outR[i])) {
        ok = false;
      }
      p = std::max(p, std::max(std::fabs(outL[i]), std::fabs(outR[i])));
    }
    std::printf("square peak %.8f\n", p);
    expect(ok && p <= kCeiling, "full-scale square finite and under ceiling");

    std::mt19937 rng(2);
    std::uniform_real_distribution<float> dist(-1.8f, 1.8f);
    for (int i = 0; i < n; ++i) {
      const bool burst = (i / 2400) % 2 == 0;
      inL[i] = burst ? dist(rng) : 0.0f;
      inR[i] = burst ? dist(rng) : 0.0f;
    }
    lim.reset();
    run(lim, inL, inR, outL, outR);
    ok = true;
    p = 0.0f;
    for (int i = 0; i < n; ++i) {
      if (!finite(outL[i]) || !finite(outR[i])) {
        ok = false;
      }
      p = std::max(p, std::max(std::fabs(outL[i]), std::fabs(outR[i])));
    }
    std::printf("noise burst peak %.8f\n", p);
    expect(ok && p <= kCeiling, "noise bursts finite and under ceiling");
  }

  // (d) release: after a loud burst, gain returns to 1 within ~3x release
  {
    const int burst = (int)(0.050f * kSr);
    const int tail = (int)(0.400f * kSr);
    const int n = delay + burst + tail;
    std::vector<float> inL(n, 0.0f), inR(n, 0.0f), outL, outR;
    for (int i = 0; i < burst; ++i) {
      inL[i] = 1.8f;
      inR[i] = 1.8f;
    }
    lim.reset();
    int recovered = -1;
    for (int i = 0; i < n; ++i) {
      float l = inL[i];
      float r = inR[i];
      lim.process(l, r);
      if (i >= delay + burst && lim.gain() == 1.0f && recovered < 0) {
        recovered = i - (delay + burst);
      }
    }
    const float recoveredMs = recovered < 0 ? -1.0f : 1000.0f * (float)recovered / kSr;
    std::printf("release to gain 1.0 in %.3f ms\n", recoveredMs);
    expect(recovered >= 0 && recoveredMs <= 300.0f, "gain returns to 1.0 within 3x release");
  }

  // (e) click check on a sine that exceeds the ceiling
  {
    const int n = (int)kSr;
    std::vector<float> inL(n), inR(n), outL, outR;
    const float amp = 1.8f * kCeiling;
    for (int i = 0; i < n; ++i) {
      inL[i] = amp * std::sin(2.0f * kPi * 440.0f * (float)i / kSr);
      inR[i] = inL[i];
    }
    lim.reset();
    run(lim, inL, inR, outL, outR);
    const float inStep = maxStep(inL);
    std::vector<float> delayedOut(outL.begin() + delay, outL.end());
    const float outStep = maxStep(delayedOut);
    const float ratio = outStep / std::max(inStep, 1.0e-12f);
    std::printf("click ratio %.6f (in step %.6f out step %.6f)\n", ratio, inStep, outStep);
    expect(ratio <= 1.05f, "limited sine step stays near the input step");
  }

  // (f) stereo link: left-only peak reduces both channels by the same gain
  {
    const int n = delay + 256;
    std::vector<float> inL(n, 0.5f), inR(n, 0.25f), outL, outR;
    inL[delay + 32] = 1.8f;
    lim.reset();
    run(lim, inL, inR, outL, outR);
    const int at = delay + delay + 32;
    const float gL = outL[at] / 1.8f;
    const float gR = outR[at] / 0.25f;
    std::printf("stereo link gainL %.8f gainR %.8f\n", gL, gR);
    expect(std::fabs(gL - gR) <= 1.0e-6f, "left peak reduces both channels equally");
    expect(std::max(std::fabs(outL[at]), std::fabs(outR[at])) <= kCeiling,
           "linked peak stays under ceiling");
  }

  // Old vs new: every output sample must match exactly.
  {
    const int n = (int)kSr;
    std::vector<float> inL(n), inR(n);
    std::vector<float> oldL, oldR, newL, newR, blkL, blkR;
    OldMasterLimiter oldLim;
    MasterLimiter newLim;
    oldLim.prepare(kSr);
    newLim.prepare(kSr);

    auto checkCase = [&](const char* name) {
      oldLim.reset();
      newLim.reset();
      runOld(oldLim, inL, inR, oldL, oldR);
      newLim.reset();
      run(newLim, inL, inR, newL, newR);
      const bool sampleExact = sameSamples(oldL, oldR, newL, newR);
      newLim.reset();
      runBlock(newLim, inL, inR, blkL, blkR, 192);
      const bool blockExact = sameSamples(oldL, oldR, blkL, blkR);
      std::vector<float> interleaved((size_t)n * 2);
      for (int i = 0; i < n; ++i) {
        interleaved[(size_t)i * 2] = inL[i];
        interleaved[(size_t)i * 2 + 1] = inR[i];
      }
      newLim.reset();
      int at = 0;
      while (at < n) {
        const int m = std::min(192, n - at);
        newLim.processInterleaved(interleaved.data() + at * 2, m, 2);
        at += m;
      }
      bool interleavedExact = true;
      for (int i = 0; i < n; ++i) {
        if (interleaved[(size_t)i * 2] != oldL[i] || interleaved[(size_t)i * 2 + 1] != oldR[i]) {
          interleavedExact = false;
          break;
        }
      }
      std::printf("identical %s sample=%s block=%s interleaved=%s\n", name,
                  sampleExact ? "yes" : "no", blockExact ? "yes" : "no",
                  interleavedExact ? "yes" : "no");
      expect(sampleExact && blockExact && interleavedExact, name);
    };

    std::mt19937 rng(3);
    std::uniform_real_distribution<float> noise(-1.8f, 1.8f);
    for (int i = 0; i < n; ++i) {
      inL[i] = noise(rng);
      inR[i] = noise(rng);
    }
    checkCase("old vs new random noise");

    for (int i = 0; i < n; ++i) {
      inL[i] = 0.9f * std::sin(2.0f * kPi * 1000.0f * (float)i / kSr);
      inR[i] = 0.7f * std::sin(2.0f * kPi * 700.0f * (float)i / kSr);
    }
    checkCase("old vs new sine below ceiling");

    const float amp = 1.8f * kCeiling;
    for (int i = 0; i < n; ++i) {
      inL[i] = amp * std::sin(2.0f * kPi * 440.0f * (float)i / kSr);
      inR[i] = amp * std::sin(2.0f * kPi * 660.0f * (float)i / kSr);
    }
    checkCase("old vs new sine above ceiling");

    for (int i = 0; i < n; ++i) {
      const bool burst = (i / 2400) % 2 == 0;
      const float s = ((i / 48) % 2 == 0) ? 1.0f : -1.0f;
      inL[i] = burst ? s : 0.0f;
      inR[i] = burst ? -s : 0.0f;
    }
    checkCase("old vs new square bursts");

    std::fill(inL.begin(), inL.end(), 0.2f);
    std::fill(inR.begin(), inR.end(), 0.2f);
    for (int i = n / 2; i < n; ++i) {
      inL[i] = 1.8f;
      inR[i] = 1.8f;
    }
    checkCase("old vs new step");
  }

  std::printf(gFails ? "RESULT FAIL %d\n" : "RESULT PASS\n", gFails);
  return gFails ? 1 : 0;
}

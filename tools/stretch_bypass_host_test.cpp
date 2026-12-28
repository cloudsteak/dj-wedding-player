// Host-side checks for neutral keylock bypass. Not part of the Android build.
#include "../app/src/main/cpp/engine/stretch_bypass.hpp"
#include "../app/src/main/cpp/third_party/signalsmith-stretch/signalsmith-stretch.h"

#include <cmath>
#include <cstdio>
#include <vector>

static int gFails = 0;

static void expect(bool ok, const char* name) {
  std::printf("%s %s\n", ok ? "PASS" : "FAIL", name);
  if (!ok) {
    gFails += 1;
  }
}

struct ClickTrack {
  int sr = 48000;
  std::vector<float> L, R;
};

static ClickTrack makeClicks(int sr, double seconds) {
  ClickTrack t;
  t.sr = sr;
  const int n = (int)std::llround(seconds * sr);
  t.L.assign((size_t)n, 0.0f);
  t.R.assign((size_t)n, 0.0f);
  const double beat = 0.5 * (double)sr; // 120 BPM
  for (int i = 0; i < n; ++i) {
    const float s = 0.15f * std::sin(2.0f * 3.14159265f * 220.0f * (float)i / (float)sr);
    t.L[(size_t)i] = s;
    t.R[(size_t)i] = s;
  }
  for (int b = 0;; ++b) {
    const int i = (int)std::llround((double)b * beat);
    if (i >= n) {
      break;
    }
    t.L[(size_t)i] = 0.9f;
    t.R[(size_t)i] = 0.9f;
    if (i + 1 < n) {
      t.L[(size_t)i + 1] = -0.4f;
      t.R[(size_t)i + 1] = -0.4f;
    }
  }
  return t;
}

static void readResample(const ClickTrack& src, double pos, double step, float* L, float* R,
                         int n) {
  for (int i = 0; i < n; ++i) {
    const double p = pos + (double)i * step;
    const int i0 = (int)std::floor(p);
    const float frac = (float)(p - (double)i0);
    auto sample = [&](const std::vector<float>& ch, int idx) {
      if (idx < 0 || idx >= (int)ch.size()) {
        return 0.0f;
      }
      return ch[(size_t)idx];
    };
    L[i] = sample(src.L, i0) * (1.0f - frac) + sample(src.L, i0 + 1) * frac;
    R[i] = sample(src.R, i0) * (1.0f - frac) + sample(src.R, i0 + 1) * frac;
  }
}

static void readDirect(const ClickTrack& src, double pos, float* L, float* R, int n) {
  readResample(src, pos, 1.0, L, R, n);
}

static float maxStep(const std::vector<float>& x) {
  float m = 0.0f;
  for (size_t i = 1; i < x.size(); ++i) {
    m = std::max(m, std::fabs(x[i] - x[i - 1]));
  }
  return m;
}

static bool allFinite(const std::vector<float>& x) {
  for (float v : x) {
    if (!std::isfinite(v)) {
      return false;
    }
  }
  return true;
}

static bool hasSilenceGap(const std::vector<float>& x, int run) {
  int z = 0;
  for (float v : x) {
    if (std::fabs(v) < 1.0e-8f) {
      z += 1;
      if (z >= run) {
        return true;
      }
    } else {
      z = 0;
    }
  }
  return false;
}

static std::vector<int> clickPeaks(const std::vector<float>& x, float thresh) {
  std::vector<int> peaks;
  for (int i = 1; i + 1 < (int)x.size(); ++i) {
    if (x[(size_t)i] >= thresh && x[(size_t)i] >= x[(size_t)i - 1] &&
        x[(size_t)i] >= x[(size_t)i + 1]) {
      if (peaks.empty() || i - peaks.back() > 8) {
        peaks.push_back(i);
      }
    }
  }
  return peaks;
}

struct DeckSim {
  ClickTrack src;
  signalsmith::stretch::SignalsmithStretch<float> stretcher;
  StretchBypass bypass;
  double playhead = 0.0;
  double stretchRead = 0.0;
  double stretchInAccum = 0.0;
  bool primed = false;
  std::vector<float> inL, inR, stL, stR, byL, byR;

  void prepare() {
    stretcher.presetCheaper(2, (float)src.sr, true);
    stretcher.setTransposeFactor(1.0f);
    const int need = stretcher.outputSeekLength(2.0f) + 2048;
    inL.assign((size_t)need, 0.0f);
    inR.assign((size_t)need, 0.0f);
    stL.assign(2048, 0.0f);
    stR.assign(2048, 0.0f);
    byL.assign(2048, 0.0f);
    byR.assign(2048, 0.0f);
    bypass.reset();
  }

  void prime(float rate) {
    int need = stretcher.outputSeekLength(rate);
    if (need < 1) {
      need = 1;
    }
    if ((int)inL.size() < need) {
      inL.resize((size_t)need);
      inR.resize((size_t)need);
    }
    readDirect(src, playhead, inL.data(), inR.data(), need);
    float* ptrs[2] = {inL.data(), inR.data()};
    stretcher.outputSeek(ptrs, need);
    stretchRead = playhead + (double)need;
    stretchInAccum = 0.0;
    primed = true;
  }

  void renderStretch(float rate, float* L, float* R, int frames) {
    if (!primed) {
      prime(rate);
    }
    stretchInAccum += (double)frames * (double)rate;
    int inN = (int)stretchInAccum;
    stretchInAccum -= (double)inN;
    inN = std::max(1, std::min(inN, (int)inL.size()));
    readDirect(src, stretchRead, inL.data(), inR.data(), inN);
    stretchRead += (double)inN;
    float* inPtrs[2] = {inL.data(), inR.data()};
    float* outPtrs[2] = {L, R};
    stretcher.process(inPtrs, inN, outPtrs, frames);
  }

  void renderBypass(float rate, float* L, float* R, int frames) {
    for (int i = 0; i < frames; ++i) {
      const double p = playhead + (double)i * (double)rate;
      const int i0 = (int)std::floor(p);
      const float frac = (float)(p - (double)i0);
      auto sample = [&](const std::vector<float>& ch, int idx) {
        if (idx < 0 || idx >= (int)ch.size()) {
          return 0.0f;
        }
        return ch[(size_t)idx];
      };
      const float l0 = sample(src.L, i0);
      const float r0 = sample(src.R, i0);
      const float l1 = sample(src.L, i0 + 1);
      const float r1 = sample(src.R, i0 + 1);
      L[i] = l0 * (1.0f - frac) + l1 * frac;
      R[i] = r0 * (1.0f - frac) + r1 * frac;
    }
  }

  void render(float rate, float* L, float* R, int frames) {
    bool change = false;
    const bool useBypass = bypass.update(rate, 1.0f, src.sr, change);
    if (change) {
      if (!useBypass) {
        primed = false;
        prime(rate);
        bypass.beginCrossfade(src.sr, useBypass);
      } else if (primed) {
        bypass.beginCrossfade(src.sr, useBypass);
      }
    }
    if (bypass.xfLeft > 0) {
      renderStretch(rate, stL.data(), stR.data(), frames);
      renderBypass(rate, byL.data(), byR.data(), frames);
      for (int i = 0; i < frames; ++i) {
        float outG = 0.0f;
        float inG = 1.0f;
        if (bypass.xfLeft > 0) {
          const int idx = bypass.xfTotal - bypass.xfLeft;
          StretchBypass::equalPower(idx, bypass.xfTotal, outG, inG);
          bypass.xfLeft -= 1;
        }
        if (bypass.xfToBypass) {
          L[i] = stL[i] * outG + byL[i] * inG;
          R[i] = stR[i] * outG + byR[i] * inG;
        } else {
          L[i] = byL[i] * outG + stL[i] * inG;
          R[i] = byR[i] * outG + stR[i] * inG;
        }
      }
    } else if (useBypass) {
      renderBypass(rate, L, R, frames);
    } else {
      renderStretch(rate, L, R, frames);
    }
    playhead += (double)frames * (double)rate;
    bypass.tickHold(frames);
  }
};

int main() {
  const int sr = 48000;
  ClickTrack src = makeClicks(sr, 8.0);

  // Bit-exact: neutral bypass equals the direct/resample path at rate 1.
  {
    StretchBypass policy;
    bool change = false;
    const bool active = policy.update(1.0f, 1.0f, sr, change);
    expect(active && change, "enters bypass at rate 1");
    DeckSim deck;
    deck.src = src;
    deck.prepare();
    deck.playhead = 1000.0;
    std::vector<float> directL(192), directR(192), byL(192), byR(192);
    bool same = true;
    double pos = 1000.0;
    for (int c = 0; c < 50; ++c) {
      readResample(src, pos, 1.0, directL.data(), directR.data(), 192);
      deck.render(1.0f, byL.data(), byR.data(), 192);
      for (int i = 0; i < 192; ++i) {
        if (directL[i] != byL[i] || directR[i] != byR[i]) {
          same = false;
        }
      }
      pos += 192.0;
    }
    expect(same, "bypass bit-exact vs direct rate-1 path");
  }

  // Hysteresis: 1.00005 stays in bypass, 1.0006 leaves.
  {
    StretchBypass policy;
    bool change = false;
    policy.update(1.0f, 1.0f, sr, change);
    policy.tickHold(policy.holdFrames(sr));
    const bool stay = policy.update(1.00005f, 1.0f, sr, change);
    expect(stay && !change, "hysteresis holds bypass at 1.00005");
    policy.tickHold(policy.holdFrames(sr));
    const bool leave = policy.update(1.0006f, 1.0f, sr, change);
    expect(!leave && change, "leaves bypass at 1.0006");
  }

  // Transitions on a click track.
  {
    DeckSim deck;
    deck.src = src;
    deck.prepare();
    deck.playhead = 0.25 * sr;
    const int frames = 192;
    const int total = sr * 3;
    std::vector<float> outL((size_t)total), outR((size_t)total);
    std::vector<float> bufL(frames), bufR(frames);
    int written = 0;
    float rate = 1.0f;
    const int switchAt = sr; // 1.0 s
    const int backAt = sr * 2;
    while (written + frames <= total) {
      if (written >= switchAt && written < backAt) {
        rate = 1.03f;
      } else {
        rate = 1.0f;
      }
      deck.render(rate, bufL.data(), bufR.data(), frames);
      for (int i = 0; i < frames; ++i) {
        outL[(size_t)(written + i)] = bufL[i];
        outR[(size_t)(written + i)] = bufR[i];
      }
      written += frames;
    }
    expect(allFinite(outL) && allFinite(outR), "transition output finite");
    expect(!hasSilenceGap(outL, 48), "no 1 ms silence gap");

    // Reference clicks from the source, mapped through the same playhead law.
    std::vector<float> refL((size_t)total, 0.0f);
    double ph = 0.25 * sr;
    rate = 1.0f;
    written = 0;
    while (written + frames <= total) {
      if (written >= switchAt && written < backAt) {
        rate = 1.03f;
      } else {
        rate = 1.0f;
      }
      float tmpR[192];
      readResample(src, ph, (double)rate, refL.data() + written, tmpR, frames);
      ph += (double)frames * (double)rate;
      written += frames;
    }
    const auto got = clickPeaks(outL, 0.35f);
    const auto want = clickPeaks(refL, 0.35f);
    std::printf("GOT");
    for (int p : got) {
      std::printf(" %d", p);
    }
    std::printf("\nWANT");
    for (int p : want) {
      std::printf(" %d", p);
    }
    std::printf("\n");
    int maxErr = 0;
    int matched = 0;
    for (int w : want) {
      int best = 1 << 30;
      for (int g : got) {
        best = std::min(best, std::abs(g - w));
      }
      if (best < (1 << 30)) {
        maxErr = std::max(maxErr, best);
        matched += 1;
      }
    }
    const double errMs = 1000.0 * (double)maxErr / (double)sr;
    std::printf("ALIGN clicks got=%d want=%d matched=%d maxErrSamples=%d maxErrMs=%.3f\n",
                (int)got.size(), (int)want.size(), matched, maxErr, errMs);
    expect(matched == (int)want.size() && errMs <= 1.0, "transition alignment <= 1 ms");

    const float signalStep = maxStep(src.L);
    float jump = 0.0f;
    const int fade = (int)std::lround(0.020 * sr);
    for (int edge : {switchAt, backAt}) {
      const int a = std::max(1, edge - fade);
      const int b = std::min(total - 1, edge + fade * 2);
      for (int i = a; i <= b; ++i) {
        jump = std::max(jump, std::fabs(outL[(size_t)i] - outL[(size_t)(i - 1)]));
      }
    }
    const float ratio = signalStep > 0.0f ? jump / signalStep : 0.0f;
    std::printf("CLICK ratio=%.6f jump=%.6f signalStep=%.6f\n", ratio, jump, signalStep);
    expect(ratio < 2.0f, "click ratio under 2");
  }

  std::printf("%s\n", gFails == 0 ? "ALL PASS" : "FAILED");
  return gFails == 0 ? 0 : 1;
}

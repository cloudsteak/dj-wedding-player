// Host-side checks for the 4-bar emergency loop. Not part of the Android build.
#include "../app/src/main/cpp/engine/emergency_loop.hpp"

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
  float bpm = 120.0f;
  std::vector<float> L, R;
};

static ClickTrack makeClicks(float bpm, int sr, double seconds) {
  ClickTrack t;
  t.sr = sr;
  t.bpm = bpm;
  const int n = (int)std::llround(seconds * sr);
  t.L.assign((size_t)n, 0.0f);
  t.R.assign((size_t)n, 0.0f);
  const double beat = 60.0 / (double)bpm * (double)sr;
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

static void runCase(float bpm, float rate, int sr, double failAtSec, const char* label) {
  ClickTrack src = makeClicks(bpm, sr, 20.0);
  EmergencyLoop loop;
  loop.prepare(sr);
  const int failAt = (int)std::llround(failAtSec * sr);
  for (int i = 0; i < failAt && i < (int)src.L.size(); ++i) {
    loop.push(src.L[(size_t)i], src.R[(size_t)i]);
  }
  loop.enter((double)failAt, bpm, EmergencyLoop::kReasonInject);

  const int64_t expectLen = EmergencyLoop::loopFramesForBpm(bpm, sr);
  const int64_t err = std::llabs(loop.loopLen - expectLen);
  std::printf("  %s loopLen=%lld expect=%lld err=%lld samples\n", label,
              (long long)loop.loopLen, (long long)expectLen, (long long)err);
  expect(err <= 1, label);

  const int outN = (int)std::llround(20.0 * 60.0 / (double)bpm / (double)rate * sr);
  std::vector<float> outL((size_t)outN, 0.0f);
  float oneL = 0.0f, oneR = 0.0f;
  double readPos = (double)failAt;
  const int skip = (int)std::llround(0.012 * sr);
  for (int i = 0; i < outN; ++i) {
    loop.read(readPos, &oneL, &oneR, 1);
    outL[(size_t)i] = oneL;
    readPos += (double)rate;
    readPos = loop.wrapPlayhead(readPos);
  }
  std::vector<float> steady(outL.begin() + skip, outL.end());
  const auto peaks = clickPeaks(steady, 0.35f);
  expect(peaks.size() >= 8, "enough clicks to measure period");
  double periodErr = 1.0e9;
  int measured = 0;
  if (peaks.size() >= 17) {
    // 16 beats later the same click should return.
    measured = peaks[16] - peaks[0];
    const double expectPeriod = 16.0 * 60.0 / (double)bpm / (double)rate * sr;
    periodErr = std::fabs((double)measured - expectPeriod);
  }
  std::printf("  %s period=%d expect=%.3f err=%.3f samples clicks=%d\n", label, measured,
              16.0 * 60.0 / (double)bpm / (double)rate * sr, periodErr, (int)peaks.size());
  expect(periodErr <= 1.5, "period within 1.5 output samples");

  const float signalStep = maxStep(src.L);
  const float loopStep = maxStep(steady);
  const float ratio = signalStep > 1.0e-9f ? loopStep / signalStep : loopStep;
  std::printf("  %s clickRatio=%.6f signalStep=%.6f loopStep=%.6f\n", label, ratio, signalStep,
              loopStep);
  expect(allFinite(steady), "loop output finite");
  expect(ratio < 1.25f, "crossfade click ratio under 1.25");
}

int main() {
  constexpr int sr = 48000;
  runCase(80.0f, 1.0f, sr, 14.0, "80 BPM");
  runCase(124.0f, 1.0f, sr, 12.0, "124 BPM");
  runCase(174.0f, 1.0f, sr, 10.0, "174 BPM");
  runCase(124.0f, 1.08f, sr, 12.0, "124 BPM +8%");

  {
    EmergencyLoop loop;
    loop.prepare(sr);
    ClickTrack src = makeClicks(124.0f, sr, 2.0);
    for (int i = 0; i < 8000; ++i) {
      loop.push(src.L[(size_t)i], src.R[(size_t)i]);
    }
    loop.enter(8000.0, 124.0f, EmergencyLoop::kReasonRead);
    std::printf("  early loopLen=%lld have=%d\n", (long long)loop.loopLen, loop.historyFrames());
    expect(loop.loopLen == 8000, "early failure loops available history");
    std::vector<float> L(16000), R(16000);
    double pos = 8000.0;
    float peak = 0.0f;
    for (int i = 0; i < 16000; ++i) {
      float l = 0.0f, r = 0.0f;
      loop.read(pos, &l, &r, 1);
      L[(size_t)i] = l;
      R[(size_t)i] = r;
      peak = std::max(peak, std::fabs(l));
      pos += 1.0;
      pos = loop.wrapPlayhead(pos);
    }
    std::printf("  early peak=%.6f\n", peak);
    expect(allFinite(L) && allFinite(R), "early failure finite");
    expect(peak > 0.1f, "early failure not silent");
  }

  {
    EmergencyLoop loop;
    loop.prepare(sr);
    loop.enter(0.0, 120.0f, EmergencyLoop::kReasonDecode);
    const int fade = (int)std::llround(0.050 * sr);
    std::vector<float> L((size_t)fade + 100), R((size_t)fade + 100);
    loop.read(0.0, L.data(), R.data(), (int)L.size());
    expect(allFinite(L) && allFinite(R), "no-history finite");
    float tail = 0.0f;
    for (int i = fade; i < (int)L.size(); ++i) {
      tail = std::max(tail, std::fabs(L[(size_t)i]));
    }
    expect(tail < 1.0e-6f, "no-history silent after 50 ms");
    std::printf("  no-history fadeFrames=%d tail=%.8f\n", fade, tail);
  }

  {
    EmergencyLoop a;
    EmergencyLoop b;
    a.prepare(sr);
    b.prepare(sr);
    ClickTrack src = makeClicks(124.0f, sr, 1.0);
    const int n = (int)src.L.size();
    for (int i = 0; i < n; ++i) {
      a.push(src.L[(size_t)i], src.R[(size_t)i]);
    }
    b.pushBlock(src.L.data(), src.R.data(), n);
    bool exact = a.written == b.written && a.writePos == b.writePos && a.lastL == b.lastL &&
                 a.lastR == b.lastR && a.pcm.size() == b.pcm.size();
    if (exact) {
      for (size_t i = 0; i < a.pcm.size(); ++i) {
        if (a.pcm[i] != b.pcm[i]) {
          exact = false;
          break;
        }
      }
    }
    expect(exact, "pushBlock matches per-sample push");
  }

  if (gFails) {
    std::printf("FAILED %d\n", gFails);
  } else {
    std::printf("ALL PASS\n");
  }
  return gFails ? 1 : 0;
}

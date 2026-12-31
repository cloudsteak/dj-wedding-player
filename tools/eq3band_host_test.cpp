// Host-side checks for Eq3Band. Not part of the Android build.
#include "eq3band.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <random>
#include <vector>

namespace {

constexpr float kSr = 48000.0f;
constexpr float kPi = 3.14159265358979323846f;

float db(float x) { return 20.0f * std::log10(std::max(x, 1.0e-20f)); }

float bandGain(float dbv) {
  if (dbv >= 0.0f) {
    return std::pow(10.0f, dbv / 20.0f);
  }
  return std::max(0.0f, 1.0f + dbv / 12.0f);
}

void applyBands(Eq3Band& eq, float lo, float mid, float hi) {
  eq.setBands(lo, mid, hi, bandGain(lo), bandGain(mid), bandGain(hi));
}

bool finite(float x) { return std::isfinite(x); }

int gFails = 0;

void expect(bool ok, const char* msg) {
  if (!ok) {
    std::printf("FAIL %s\n", msg);
    ++gFails;
  } else {
    std::printf("PASS %s\n", msg);
  }
}

}  // namespace

int main() {
  Eq3Band eq;
  eq.prepare(kSr);
  applyBands(eq, 0, 0, 0);

  // (a) bypass exactness
  {
    std::mt19937 rng(1);
    std::uniform_real_distribution<float> dist(-1.0f, 1.0f);
    bool exact = true;
    for (int i = 0; i < 48000; ++i) {
      float l = dist(rng);
      float r = dist(rng);
      const float inL = l;
      const float inR = r;
      eq.process(l, r);
      if (l != inL || r != inR) {
        exact = false;
        break;
      }
    }
    expect(exact, "bypass random bit-exact");

    exact = true;
    for (int i = 0; i < 48000; ++i) {
      const float s = std::sin(2.0f * kPi * 1000.0f * (float)i / kSr);
      float l = s;
      float r = s * 0.5f;
      eq.process(l, r);
      if (l != s || r != s * 0.5f) {
        exact = false;
        break;
      }
    }
    expect(exact, "bypass sine bit-exact");
  }

  // (b) active path, unity gains, bypass forced off
  eq.reset();
  eq.setForceActive(true);
  applyBands(eq, 0, 0, 0);
  const float freqs[] = {20, 50, 100, 250, 500, 1000, 2500, 5000, 10000, 16000};
  std::printf("freq_hz mag_db peak_in peak_out peak_db\n");
  bool magOk = true;
  bool peakOk = true;
  for (float f : freqs) {
    eq.reset();
    eq.setForceActive(true);
    applyBands(eq, 0, 0, 0);
    const int settle = (int)kSr;  // 1 s
    const int measure = (int)kSr; // 1 s
    double inSq = 0, outSq = 0;
    float peakIn = 0, peakOut = 0;
    for (int i = 0; i < settle + measure; ++i) {
      const float s = std::sin(2.0f * kPi * f * (float)i / kSr);
      float l = s;
      float r = s;
      eq.process(l, r);
      if (i >= settle) {
        inSq += (double)s * (double)s;
        outSq += (double)l * (double)l;
        peakIn = std::max(peakIn, std::fabs(s));
        peakOut = std::max(peakOut, std::fabs(l));
      }
    }
    const float magDb = 10.0f * std::log10((float)(outSq / std::max(inSq, 1.0e-30)));
    // Sampled peaks miss the crest at some frequencies (16 kHz at 48 kHz).
    // Full-scale sine amplitude is RMS * sqrt(2); the generator peak is 1.
    const float inRmsPeak = std::sqrt((float)(inSq / (double)measure)) * 1.414213562f;
    const float outRmsPeak = std::sqrt((float)(outSq / (double)measure)) * 1.414213562f;
    const float peakDb = db(outRmsPeak) - db(1.0f);
    std::printf("%.0f %.4f sampled_in %.6f sampled_out %.6f rms_peak_in %.6f rms_peak_out %.6f peak_db %.4f\n",
                f, magDb, peakIn, peakOut, inRmsPeak, outRmsPeak, peakDb);
    if (std::fabs(magDb) > 0.1f) magOk = false;
    if (std::fabs(peakDb) > 0.1f) peakOk = false;
  }
  expect(magOk, "active unity magnitude within 0.1 dB");
  expect(peakOk, "active unity sine peak within 0.1 dB");

  // (c) click tests
  auto maxStep = [](const std::vector<float>& x) {
    float m = 0;
    for (size_t i = 1; i < x.size(); ++i) {
      m = std::max(m, std::fabs(x[i] - x[i - 1]));
    }
    return m;
  };

  {
    eq.reset();
    eq.setForceActive(false);
    applyBands(eq, 0, 0, 0);
    const int n = (int)kSr;
    std::vector<float> in(n), out(n);
    for (int i = 0; i < n; ++i) {
      in[i] = std::sin(2.0f * kPi * 1000.0f * (float)i / kSr);
      if (i == n / 2) {
        applyBands(eq, 0, 1.0f, 0);  // leave bypass, mid +1 dB
      }
      if (i == (3 * n) / 4) {
        applyBands(eq, 0, 0, 0);  // return to bypass
      }
      float l = in[i];
      float r = in[i];
      eq.process(l, r);
      out[i] = l;
    }
    const float inStep = maxStep(in);
    const float outStep = maxStep(out);
    const float ratio = outStep / std::max(inStep, 1.0e-12f);
    std::printf("toggle jump ratio %.4f (in %.6f out %.6f)\n", ratio, inStep, outStep);
    expect(ratio <= 1.5f, "bypass toggle jump <= 1.5x");
  }

  {
    eq.reset();
    eq.setForceActive(false);
    applyBands(eq, 0, 0, 0);
    const int n = (int)kSr;
    std::vector<float> in(n), out(n);
    for (int i = 0; i < n; ++i) {
      in[i] = std::sin(2.0f * kPi * 1000.0f * (float)i / kSr);
      if (i == n / 2) {
        applyBands(eq, 0, 0.5f, 0);  // one 0.5 dB step off center
      }
      float l = in[i];
      float r = in[i];
      eq.process(l, r);
      out[i] = l;
    }
    const float inStep = maxStep(in);
    const float outStep = maxStep(out);
    const float ratio = outStep / std::max(inStep, 1.0e-12f);
    std::printf("knob jump ratio %.4f (in %.6f out %.6f)\n", ratio, inStep, outStep);
    expect(ratio <= 1.5f, "knob step jump <= 1.5x");
  }

  // (d) knob extremes
  {
    const float extremes[][3] = {
        {6, 0, 0}, {-26, 0, 0}, {0, 6, 0}, {0, -26, 0}, {0, 0, 6}, {0, 0, -26},
        {6, 6, 6}, {-26, -26, -26},
    };
    bool stable = true;
    for (auto& e : extremes) {
      eq.reset();
      eq.setForceActive(true);
      applyBands(eq, e[0], e[1], e[2]);
      float peak = 0;
      for (int i = 0; i < (int)kSr; ++i) {
        float l = 0.9f * std::sin(2.0f * kPi * 80.0f * (float)i / kSr);
        float r = 0.9f * std::sin(2.0f * kPi * 3000.0f * (float)i / kSr);
        eq.process(l, r);
        if (!finite(l) || !finite(r)) {
          stable = false;
          break;
        }
        peak = std::max(peak, std::max(std::fabs(l), std::fabs(r)));
      }
      std::printf("extreme %.0f/%.0f/%.0f peak %.4f\n", e[0], e[1], e[2], peak);
      if (peak > 8.0f) stable = false;
    }
    expect(stable, "extremes stable, finite, no runaway");
  }

  std::printf(gFails ? "RESULT FAIL %d\n" : "RESULT PASS\n", gFails);
  return gFails ? 1 : 0;
}

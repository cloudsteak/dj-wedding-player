// WeddingCue 3-band EQ.
// Linkwitz-Riley 4th-order crossovers (public-domain formulas via biquad.hpp).
// Low band is allpass-compensated at the upper crossover so the three bands
// sum to a cascade of allpasses (flat magnitude) when every gain is unity.
#pragma once

#include "biquad.hpp"

#include <algorithm>
#include <cmath>

struct Eq3Band {
  static constexpr float kLowHz = 246.0f;
  static constexpr float kHighHz = 2484.0f;
  static constexpr float kCenterDb = 0.05f;
  static constexpr float kFadeSec = 0.015f;
  static constexpr float kGainSmoothSec = 0.015f;

  void prepare(float sampleRate) {
    sr_ = sampleRate > 1.0f ? sampleRate : 48000.0f;
    lowLpL_.lowPass(sr_, kLowHz);
    lowLpR_.lowPass(sr_, kLowHz);
    lowApL_.allPass(sr_, kHighHz);
    lowApR_.allPass(sr_, kHighHz);
    midHpL_.highPass(sr_, kLowHz);
    midHpR_.highPass(sr_, kLowHz);
    midLpL_.lowPass(sr_, kHighHz);
    midLpR_.lowPass(sr_, kHighHz);
    hiHp1L_.highPass(sr_, kLowHz);
    hiHp1R_.highPass(sr_, kLowHz);
    hiHp2L_.highPass(sr_, kHighHz);
    hiHp2R_.highPass(sr_, kHighHz);
    const float fadeN = std::max(1.0f, kFadeSec * sr_);
    fadeStep_ = 1.0f / fadeN;
    gainCoeff_ = 1.0f - std::exp(-1.0f / (kGainSmoothSec * sr_));
  }

  void reset() {
    lowLpL_.reset();
    lowLpR_.reset();
    lowApL_.reset();
    lowApR_.reset();
    midHpL_.reset();
    midHpR_.reset();
    midLpL_.reset();
    midLpR_.reset();
    hiHp1L_.reset();
    hiHp1R_.reset();
    hiHp2L_.reset();
    hiHp2R_.reset();
    wet_ = wetTarget_;
    gLow_ = tLow_;
    gMid_ = tMid_;
    gHigh_ = tHigh_;
  }

  // db values are the published deck EQ settings. Linear gains use the
  // existing isolator/EQ curve already applied by the caller.
  void setBands(float lowDb, float midDb, float highDb, float lowG, float midG, float highG) {
    lowDb_ = lowDb;
    midDb_ = midDb;
    highDb_ = highDb;
    tLow_ = lowG;
    tMid_ = midG;
    tHigh_ = highG;
    updateWetTarget();
  }

  void setForceActive(bool force) {
    forceActive_ = force;
    updateWetTarget();
  }

  bool bypassed() const { return wetTarget_ <= 0.0f && wet_ <= 0.0f; }

  void process(float& l, float& r) {
    const float dryL = l;
    const float dryR = r;

    // Keep the filters running in bypass so their state stays current.
    const float loL = lowApL_.process(lowLpL_.process(dryL));
    const float midL = midLpL_.process(midHpL_.process(dryL));
    const float hiL = hiHp2L_.process(hiHp1L_.process(dryL));
    const float loR = lowApR_.process(lowLpR_.process(dryR));
    const float midR = midLpR_.process(midHpR_.process(dryR));
    const float hiR = hiHp2R_.process(hiHp1R_.process(dryR));
    flush();

    gLow_ += (tLow_ - gLow_) * gainCoeff_;
    gMid_ += (tMid_ - gMid_) * gainCoeff_;
    gHigh_ += (tHigh_ - gHigh_) * gainCoeff_;

    const float eqL = loL * gLow_ + midL * gMid_ + hiL * gHigh_;
    const float eqR = loR * gLow_ + midR * gMid_ + hiR * gHigh_;

    if (wet_ < wetTarget_) {
      wet_ = std::min(wetTarget_, wet_ + fadeStep_);
    } else if (wet_ > wetTarget_) {
      wet_ = std::max(wetTarget_, wet_ - fadeStep_);
    }

    if (wet_ <= 0.0f) {
      l = dryL;
      r = dryR;
      return;
    }
    if (wet_ >= 1.0f) {
      l = eqL;
      r = eqR;
      return;
    }
    l = dryL + (eqL - dryL) * wet_;
    r = dryR + (eqR - dryR) * wet_;
  }

 private:
  struct AllpassBiquad {
    Biquad f;

    void allPass(float sampleRate, float freq) {
      const float w0 = 2.0f * 3.14159265358979323846f * freq / sampleRate;
      const float cosw = std::cos(w0);
      const float sinw = std::sin(w0);
      const float alpha = sinw / (2.0f * LR4::kButterQ);
      const float a0 = 1.0f + alpha;
      f.b0 = (1.0f - alpha) / a0;
      f.b1 = (-2.0f * cosw) / a0;
      f.b2 = (1.0f + alpha) / a0;
      f.a1 = (-2.0f * cosw) / a0;
      f.a2 = (1.0f - alpha) / a0;
    }

    void reset() { f.reset(); }

    float process(float x) { return f.process(x); }
  };

  static float flush1(float v) { return std::fabs(v) < 1.0e-15f ? 0.0f : v; }

  static void flushBq(Biquad& b) {
    b.z1 = flush1(b.z1);
    b.z2 = flush1(b.z2);
  }

  static void flushLr(LR4& f) {
    flushBq(f.a);
    flushBq(f.b);
  }

  void flush() {
    flushLr(lowLpL_);
    flushLr(lowLpR_);
    flushBq(lowApL_.f);
    flushBq(lowApR_.f);
    flushLr(midHpL_);
    flushLr(midHpR_);
    flushLr(midLpL_);
    flushLr(midLpR_);
    flushLr(hiHp1L_);
    flushLr(hiHp1R_);
    flushLr(hiHp2L_);
    flushLr(hiHp2R_);
  }

  bool centered() const {
    return std::fabs(lowDb_) <= kCenterDb && std::fabs(midDb_) <= kCenterDb &&
           std::fabs(highDb_) <= kCenterDb;
  }

  void updateWetTarget() { wetTarget_ = (forceActive_ || !centered()) ? 1.0f : 0.0f; }

  float sr_ = 48000.0f;
  float fadeStep_ = 1.0f / 720.0f;
  float gainCoeff_ = 0.01f;
  float lowDb_ = 0, midDb_ = 0, highDb_ = 0;
  float tLow_ = 1, tMid_ = 1, tHigh_ = 1;
  float gLow_ = 1, gMid_ = 1, gHigh_ = 1;
  float wet_ = 0, wetTarget_ = 0;
  bool forceActive_ = false;

  LR4 lowLpL_, lowLpR_;
  AllpassBiquad lowApL_, lowApR_;
  LR4 midHpL_, midHpR_;
  LR4 midLpL_, midLpR_;
  LR4 hiHp1L_, hiHp1R_;
  LR4 hiHp2L_, hiHp2R_;
};

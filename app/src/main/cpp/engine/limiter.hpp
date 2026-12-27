// WeddingCue master peak limiter.
// Stereo-linked look-ahead limiter. Ceiling 0.9999. Look-ahead about 1.5 ms.
#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>

struct MasterLimiter {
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
    written_ = 0;
    gain_ = 1.0f;
    attackTarget_ = 1.0f;
    attackStep_ = 0.0f;
    dqHead_ = 0;
    dqCount_ = 0;
    minGain_.store(1.0f, std::memory_order_relaxed);
    reducedFrames_.store(0, std::memory_order_relaxed);
  }

  void resetStats() {
    minGain_.store(1.0f, std::memory_order_relaxed);
    reducedFrames_.store(0, std::memory_order_relaxed);
  }

  int lookaheadSamples() const { return lookahead_; }

  float gain() const { return gain_; }

  float minGain() const { return minGain_.load(std::memory_order_relaxed); }

  uint64_t reducedFrames() const { return reducedFrames_.load(std::memory_order_relaxed); }

  void process(float& l, float& r) {
    processSample(l, r);
  }

  // Same sample path as process(), with a quiet-block copy when the delay
  // line and the incoming block are both under the ceiling and gain is 1.
  void processBlock(float* left, float* right, int frames) {
    if (left == nullptr || right == nullptr || frames <= 0) {
      return;
    }
    if (quietBlock(left, right, frames)) {
      copyQuiet(left, right, frames, 1);
      return;
    }
    float localMin = 1.0f;
    uint64_t localReduced = 0;
    for (int i = 0; i < frames; ++i) {
      processSample(left[i], right[i], &localMin, &localReduced);
    }
    publishStats(localMin, localReduced);
  }

  void processInterleaved(float* interleaved, int frames, int channels) {
    if (interleaved == nullptr || frames <= 0 || channels < 2) {
      return;
    }
    if (quietInterleaved(interleaved, frames, channels)) {
      copyQuiet(interleaved, interleaved + 1, frames, channels);
      return;
    }
    float localMin = 1.0f;
    uint64_t localReduced = 0;
    float* p = interleaved;
    for (int i = 0; i < frames; ++i) {
      processSample(p[0], p[1], &localMin, &localReduced);
      p += channels;
    }
    publishStats(localMin, localReduced);
  }

 private:
  void processSample(float& l, float& r, float* localMin = nullptr, uint64_t* localReduced = nullptr) {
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
      pushReq(req);
      l = 0.0f;
      r = 0.0f;
      (void)localMin;
      (void)localReduced;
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
    pushReq(req);

    const float windowMin = dqVal_[dqHead_];
    applyGain(l, r, outL, outR, outReq, windowMin, localMin, localReduced);
  }

  void applyGain(float& l, float& r, float outL, float outR, float outReq, float windowMin,
                 float* localMin, uint64_t* localReduced) {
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
      if (localReduced) {
        *localReduced += 1;
        if (gain_ < *localMin) {
          *localMin = gain_;
        }
      } else {
        reducedFrames_.fetch_add(1, std::memory_order_relaxed);
        float prev = minGain_.load(std::memory_order_relaxed);
        while (gain_ < prev &&
               !minGain_.compare_exchange_weak(prev, gain_, std::memory_order_relaxed)) {
        }
      }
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

  bool delayQuiet() const {
    if (filled_ < lookahead_ || gain_ != 1.0f || attackTarget_ != 1.0f) {
      return false;
    }
    for (int i = 0; i < lookahead_; ++i) {
      if (req_[i] != 1.0f) {
        return false;
      }
    }
    return true;
  }

  bool quietBlock(const float* left, const float* right, int frames) const {
    if (!delayQuiet()) {
      return false;
    }
    for (int i = 0; i < frames; ++i) {
      if (!std::isfinite(left[i]) || !std::isfinite(right[i])) {
        return false;
      }
      if (std::fabs(left[i]) > kCeiling || std::fabs(right[i]) > kCeiling) {
        return false;
      }
    }
    return true;
  }

  bool quietInterleaved(const float* interleaved, int frames, int channels) const {
    if (!delayQuiet()) {
      return false;
    }
    for (int i = 0; i < frames; ++i) {
      const float l = interleaved[i * channels];
      const float r = interleaved[i * channels + 1];
      if (!std::isfinite(l) || !std::isfinite(r)) {
        return false;
      }
      if (std::fabs(l) > kCeiling || std::fabs(r) > kCeiling) {
        return false;
      }
    }
    return true;
  }

  void copyQuiet(float* left, float* right, int frames, int stride) {
    for (int i = 0; i < frames; ++i) {
      float* l = left + i * stride;
      float* r = right + i * stride;
      const float outL = delayL_[write_];
      const float outR = delayR_[write_];
      delayL_[write_] = *l;
      delayR_[write_] = *r;
      req_[write_] = 1.0f;
      write_ += 1;
      if (write_ >= lookahead_) {
        write_ = 0;
      }
      pushReq(1.0f);
      *l = outL;
      *r = outR;
    }
  }

  void publishStats(float localMin, uint64_t localReduced) {
    if (localReduced == 0) {
      return;
    }
    reducedFrames_.fetch_add(localReduced, std::memory_order_relaxed);
    float prev = minGain_.load(std::memory_order_relaxed);
    while (localMin < prev &&
           !minGain_.compare_exchange_weak(prev, localMin, std::memory_order_relaxed)) {
    }
  }

  void pushReq(float req) {
    while (dqCount_ > 0) {
      const int back = (dqHead_ + dqCount_ - 1) % kMaxLookahead;
      if (dqVal_[back] < req) {
        break;
      }
      dqCount_ -= 1;
    }
    const int tail = (dqHead_ + dqCount_) % kMaxLookahead;
    dqIdx_[tail] = written_;
    dqVal_[tail] = req;
    dqCount_ += 1;
    written_ += 1;
    const int64_t oldest = written_ - (int64_t)lookahead_;
    while (dqCount_ > 0 && dqIdx_[dqHead_] < oldest) {
      dqHead_ = (dqHead_ + 1) % kMaxLookahead;
      dqCount_ -= 1;
    }
  }

  float sr_ = 48000.0f;
  int lookahead_ = 72;
  float releaseStep_ = 0.0f;
  float delayL_[kMaxLookahead]{};
  float delayR_[kMaxLookahead]{};
  float req_[kMaxLookahead]{};
  int write_ = 0;
  int filled_ = 0;
  int64_t written_ = 0;
  float gain_ = 1.0f;
  float attackTarget_ = 1.0f;
  float attackStep_ = 0.0f;
  int64_t dqIdx_[kMaxLookahead]{};
  float dqVal_[kMaxLookahead]{};
  int dqHead_ = 0;
  int dqCount_ = 0;
  std::atomic<float> minGain_{1.0f};
  std::atomic<uint64_t> reducedFrames_{0};
};

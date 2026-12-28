#pragma once

// Bounded hint ring for the audio thread. Single producer, single consumer.
// When the ring is full the oldest hint is dropped; hints are not required
// for correct playback.

#include <atomic>
#include <cstdint>

struct HintRing {
  static constexpr uint32_t kCap = 64;

  void reset() {
    write_.store(0, std::memory_order_relaxed);
    read_.store(0, std::memory_order_relaxed);
  }

  // Audio thread. Overwrites the oldest slot when the ring is full.
  bool push(int value) {
    const uint32_t w = write_.load(std::memory_order_relaxed);
    slots_[w % kCap].store(value, std::memory_order_relaxed);
    write_.store(w + 1, std::memory_order_release);
    return true;
  }

  // Worker thread.
  bool pop(int& value) {
    uint32_t r = read_.load(std::memory_order_relaxed);
    const uint32_t w = write_.load(std::memory_order_acquire);
    if (w - r > kCap) {
      r = w - kCap;
    }
    if (r == w) {
      return false;
    }
    value = slots_[r % kCap].load(std::memory_order_relaxed);
    read_.store(r + 1, std::memory_order_release);
    return true;
  }

  uint32_t size() const {
    const uint32_t w = write_.load(std::memory_order_acquire);
    uint32_t r = read_.load(std::memory_order_relaxed);
    if (w - r > kCap) {
      r = w - kCap;
    }
    return w - r;
  }

 private:
  std::atomic<int> slots_[kCap]{};
  std::atomic<uint32_t> write_{0};
  std::atomic<uint32_t> read_{0};
};

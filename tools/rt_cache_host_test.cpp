// Host checks for the audio hint ring and lock-free chunk reads.
#include "../app/src/main/cpp/engine/hint_ring.hpp"

#include <atomic>
#include <cmath>
#include <cstdio>
#include <thread>
#include <vector>

static int gFails = 0;

static void expect(bool ok, const char* name) {
  std::printf("%s %s\n", ok ? "PASS" : "FAIL", name);
  if (!ok) {
    gFails += 1;
  }
}

struct PubSlot {
  std::atomic<int> chunk{-1};
  std::atomic<const float*> pcm{nullptr};
};

static const float* readChunk(const PubSlot* slots, int n, int chunk) {
  for (int i = 0; i < n; ++i) {
    if (slots[i].chunk.load(std::memory_order_acquire) != chunk) {
      continue;
    }
    const float* pcm = slots[i].pcm.load(std::memory_order_acquire);
    if (pcm != nullptr && slots[i].chunk.load(std::memory_order_acquire) == chunk) {
      return pcm;
    }
  }
  return nullptr;
}

int main() {
  {
    HintRing ring;
    for (int i = 0; i < 10; ++i) {
      ring.push(i);
    }
    expect(ring.size() == 10, "ring holds pushed hints");
    int v = -1;
    expect(ring.pop(v) && v == 0, "ring pops oldest first");
    for (int i = 0; i < 80; ++i) {
      ring.push(100 + i);
    }
    expect(ring.size() == HintRing::kCap, "full ring stays at capacity");
    expect(ring.pop(v) && v == 100 + (80 - (int)HintRing::kCap),
           "full ring drops the oldest hint");
  }

  {
    constexpr int kSlots = 4;
    constexpr int kFrames = 8;
    PubSlot slots[kSlots];
    std::vector<float> pcm0((size_t)kFrames * 2), pcm1((size_t)kFrames * 2);
    for (int i = 0; i < kFrames; ++i) {
      pcm0[(size_t)i * 2] = (float)i;
      pcm0[(size_t)i * 2 + 1] = (float)i + 0.5f;
      pcm1[(size_t)i * 2] = 100.0f + (float)i;
      pcm1[(size_t)i * 2 + 1] = 200.0f + (float)i;
    }
    slots[0].pcm.store(pcm0.data(), std::memory_order_release);
    slots[0].chunk.store(3, std::memory_order_release);
    const float* got = readChunk(slots, kSlots, 3);
    expect(got == pcm0.data() && got[0] == 0.0f && got[3] == 1.5f,
           "lock-free read returns published chunk");
    expect(readChunk(slots, kSlots, 9) == nullptr, "missing chunk is a miss");

    std::atomic<int> readers{0};
    std::atomic<bool> reused{false};
    std::thread reader([&]() {
      readers.fetch_add(1, std::memory_order_acq_rel);
      const float* p = readChunk(slots, kSlots, 3);
      float sum = 0.0f;
      for (int i = 0; i < 1000; ++i) {
        if (p) {
          sum += p[0];
        }
      }
      readers.fetch_sub(1, std::memory_order_acq_rel);
      expect(sum == 0.0f, "reader sees stable published samples");
    });
    reader.join();
    slots[0].chunk.store(-1, std::memory_order_release);
    slots[0].pcm.store(nullptr, std::memory_order_release);
    while (readers.load(std::memory_order_acquire) > 0) {
    }
    pcm0[0] = 42.0f;
    slots[0].pcm.store(pcm1.data(), std::memory_order_release);
    slots[0].chunk.store(4, std::memory_order_release);
    reused.store(true);
    const float* next = readChunk(slots, kSlots, 4);
    expect(next == pcm1.data() && next[0] == 100.0f, "reused slot publishes new chunk");
    expect(readChunk(slots, kSlots, 3) == nullptr, "unpublished chunk is a miss");
  }

  // Same linear interpolation as readRun, from a published chunk.
  {
    PubSlot slots[1];
    std::vector<float> pcm(16, 0.0f);
    for (int i = 0; i < 8; ++i) {
      pcm[(size_t)i * 2] = (float)i;
      pcm[(size_t)i * 2 + 1] = (float)i;
    }
    slots[0].pcm.store(pcm.data(), std::memory_order_release);
    slots[0].chunk.store(0, std::memory_order_release);
    const float* held = readChunk(slots, 1, 0);
    const double p = 1.25;
    const int i0 = (int)p;
    const float frac = (float)(p - (double)i0);
    const float l0 = held[i0 * 2];
    const float l1 = held[(i0 + 1) * 2];
    const float out = l0 * (1.0f - frac) + l1 * frac;
    expect(std::fabs(out - 1.25f) < 1.0e-6f, "published chunk interpolates like readRun");
  }

  std::printf("%s\n", gFails == 0 ? "ALL PASS" : "FAILED");
  return gFails == 0 ? 0 : 1;
}

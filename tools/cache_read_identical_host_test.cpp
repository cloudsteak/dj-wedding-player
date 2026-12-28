// Bit-identical check: mutex snapshot reads vs lock-free published reads.
#define DR_WAV_IMPLEMENTATION
#include "../app/src/main/cpp/third_party/dr_libs/dr_wav.h"

#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

static int gFails = 0;

static void expect(bool ok, const char* name) {
  std::printf("%s %s\n", ok ? "PASS" : "FAIL", name);
  if (!ok) {
    gFails += 1;
  }
}

static constexpr int kChunkFrames = 8192;
static constexpr int kCacheChunks = 80;

struct MutexCache {
  std::vector<std::vector<float>> chunks;
  const float* get(int chunk) const {
    if (chunk < 0 || chunk >= (int)chunks.size()) {
      return nullptr;
    }
    return chunks[(size_t)chunk].data();
  }
};

struct LockFreeCache {
  std::vector<std::atomic<int>> pubChunk;
  std::vector<std::atomic<const float*>> pubPcm;
  std::vector<std::vector<float>> slots;

  explicit LockFreeCache(int n) : pubChunk((size_t)n), pubPcm((size_t)n), slots((size_t)n) {
    for (int i = 0; i < n; ++i) {
      pubChunk[(size_t)i].store(-1, std::memory_order_relaxed);
      pubPcm[(size_t)i].store(nullptr, std::memory_order_relaxed);
    }
  }

  void publish(int slot, int chunk, const float* pcm) {
    pubPcm[(size_t)slot].store(pcm, std::memory_order_release);
    pubChunk[(size_t)slot].store(chunk, std::memory_order_release);
  }

  const float* get(int chunk) const {
    for (size_t i = 0; i < pubChunk.size(); ++i) {
      if (pubChunk[i].load(std::memory_order_acquire) != chunk) {
        continue;
      }
      const float* pcm = pubPcm[i].load(std::memory_order_acquire);
      if (pcm != nullptr && pubChunk[i].load(std::memory_order_acquire) == chunk) {
        return pcm;
      }
    }
    return nullptr;
  }
};

template <class Cache>
static void readRun(const Cache& cache, int64_t total, double pos, double step, float* L,
                    float* R, int n, float& ramp, float& lastL, float& lastR) {
  constexpr float kMissFadeStep = 1.0f / 256.0f;
  int heldChunk = -1;
  const float* held = nullptr;
  for (int k = 0; k < n; ++k) {
    const double p = pos + (double)k * step;
    if (total < 2 || p < 0.0 || p >= (double)total - 1.0) {
      L[k] = R[k] = 0.0f;
      continue;
    }
    const int64_t i0 = (int64_t)p;
    const int chunk = (int)(i0 / kChunkFrames);
    if (chunk != heldChunk) {
      heldChunk = chunk;
      held = cache.get(chunk);
    }
    if (held == nullptr) {
      ramp = std::max(0.0f, ramp - kMissFadeStep);
      L[k] = lastL * ramp;
      R[k] = lastR * ramp;
      continue;
    }
    const int off = (int)(i0 - (int64_t)chunk * kChunkFrames);
    const float l0 = held[off * 2];
    const float r0 = held[off * 2 + 1];
    float l1 = l0;
    float r1 = r0;
    if (off + 1 < kChunkFrames) {
      l1 = held[(off + 1) * 2];
      r1 = held[(off + 1) * 2 + 1];
    } else if (const float* next = cache.get(chunk + 1)) {
      l1 = next[0];
      r1 = next[1];
    }
    const float frac = (float)(p - (double)i0);
    const float l = l0 * (1.0f - frac) + l1 * frac;
    const float r = r0 * (1.0f - frac) + r1 * frac;
    lastL = l;
    lastR = r;
    if (ramp < 1.0f) {
      ramp = std::min(1.0f, ramp + kMissFadeStep);
    }
    L[k] = l * ramp;
    R[k] = r * ramp;
  }
}

static bool loadWav(const char* path, std::vector<float>& pcm, unsigned& frames) {
  unsigned channels = 0;
  unsigned sr = 0;
  drwav_uint64 total = 0;
  float* data = drwav_open_file_and_read_pcm_frames_f32(path, &channels, &sr, &total, nullptr);
  if (!data || channels < 1 || total < 2) {
    if (data) {
      drwav_free(data, nullptr);
    }
    return false;
  }
  frames = (unsigned)total;
  pcm.assign((size_t)frames * 2, 0.0f);
  for (unsigned i = 0; i < frames; ++i) {
    const float l = data[i * channels];
    const float r = channels > 1 ? data[i * channels + 1] : l;
    pcm[(size_t)i * 2] = l;
    pcm[(size_t)i * 2 + 1] = r;
  }
  drwav_free(data, nullptr);
  return true;
}

int main(int argc, char** argv) {
  const char* path = argc > 1 ? argv[1] : "app/src/androidTest/assets/loopclick.wav";
  std::vector<float> pcm;
  unsigned frames = 0;
  if (!loadWav(path, pcm, frames)) {
    std::printf("FAIL could not read %s\n", path);
    return 1;
  }

  MutexCache locked;
  const int chunkCount = (int)((frames + kChunkFrames - 1) / kChunkFrames);
  LockFreeCache published(chunkCount);
  locked.chunks.resize((size_t)chunkCount);
  for (int c = 0; c < chunkCount; ++c) {
    locked.chunks[(size_t)c].assign((size_t)kChunkFrames * 2, 0.0f);
    const int slot = c;
    published.slots[(size_t)slot].assign((size_t)kChunkFrames * 2, 0.0f);
    for (int i = 0; i < kChunkFrames; ++i) {
      const unsigned src = (unsigned)c * kChunkFrames + (unsigned)i;
      float l = 0.0f;
      float r = 0.0f;
      if (src < frames) {
        l = pcm[(size_t)src * 2];
        r = pcm[(size_t)src * 2 + 1];
      }
      locked.chunks[(size_t)c][(size_t)i * 2] = l;
      locked.chunks[(size_t)c][(size_t)i * 2 + 1] = r;
      published.slots[(size_t)slot][(size_t)i * 2] = l;
      published.slots[(size_t)slot][(size_t)i * 2 + 1] = r;
    }
    published.publish(slot, c, published.slots[(size_t)slot].data());
  }

  const int block = 192;
  std::vector<float> aL((size_t)block), aR((size_t)block), bL((size_t)block), bR((size_t)block);
  float rampA = 1.0f, lastLA = 0.0f, lastRA = 0.0f;
  float rampB = 1.0f, lastLB = 0.0f, lastRB = 0.0f;
  int mismatches = 0;
  int samples = 0;
  const double steps[] = {1.0, 1.03, 0.98, 0.5, 2.0};
  for (double step : steps) {
    rampA = rampB = 1.0f;
    lastLA = lastRA = lastLB = lastRB = 0.0f;
    for (double pos = 0.0; pos + 1.0 < (double)frames; pos += (double)block * step) {
      readRun(locked, frames, pos, step, aL.data(), aR.data(), block, rampA, lastLA, lastRA);
      readRun(published, frames, pos, step, bL.data(), bR.data(), block, rampB, lastLB, lastRB);
      for (int i = 0; i < block; ++i) {
        ++samples;
        if (std::memcmp(&aL[(size_t)i], &bL[(size_t)i], sizeof(float)) != 0 ||
            std::memcmp(&aR[(size_t)i], &bR[(size_t)i], sizeof(float)) != 0) {
          ++mismatches;
        }
      }
    }
  }

  std::printf("compared %d stereo frames from %s (%u source frames)\n", samples, path, frames);
  expect(mismatches == 0, "lock-free cache read is bit-identical to mutex snapshot");
  std::printf("%s\n", gFails == 0 ? "ALL PASS" : "FAILED");
  return gFails == 0 ? 0 : 1;
}

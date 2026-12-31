// Compare the first 10 seconds of a WAV and an AIFF/AIFC with the same
// decoders the engine uses: dr_wav for WAV, AiffDecoder for AIFF.
// Build from the repo root is documented in docs/aiff-support.md.

#define DR_WAV_IMPLEMENTATION
#include "dr_wav.h"
#include "aiff_decoder.hpp"

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <vector>

int main(int argc, char** argv) {
  if (argc != 3) {
    std::fprintf(stderr, "usage: aiff_sample_compare wav aiff\n");
    return 2;
  }
  drwav wav;
  if (!drwav_init_file(&wav, argv[1], nullptr)) {
    std::fprintf(stderr, "wav open failed\n");
    return 1;
  }
  AiffDecoder aiff;
  if (!aiff.open(argv[2])) {
    std::fprintf(stderr, "aiff open failed\n");
    drwav_uninit(&wav);
    return 1;
  }
  if (wav.channels != aiff.channels || wav.sampleRate != aiff.sampleRate) {
    std::fprintf(stderr, "format mismatch wav ch=%u sr=%u aiff ch=%u sr=%u\n",
                 wav.channels, wav.sampleRate, aiff.channels, aiff.sampleRate);
    drwav_uninit(&wav);
    return 1;
  }
  const uint64_t want = (uint64_t)wav.sampleRate * 10u;
  const uint64_t frames = want < wav.totalPCMFrameCount && want < aiff.totalFrames
                              ? want
                              : (wav.totalPCMFrameCount < aiff.totalFrames ? wav.totalPCMFrameCount
                                                                          : aiff.totalFrames);
  std::vector<float> wavPcm((size_t)frames * wav.channels);
  std::vector<float> aiffPcm((size_t)frames * aiff.channels);
  const uint64_t wavGot = drwav_read_pcm_frames_f32(&wav, frames, wavPcm.data());
  const uint64_t aiffGot = aiff.readInterleaved(aiffPcm.data(), frames);
  drwav_uninit(&wav);
  if (wavGot != frames || aiffGot != frames) {
    std::fprintf(stderr, "short read wav=%llu aiff=%llu want=%llu\n",
                 (unsigned long long)wavGot, (unsigned long long)aiffGot,
                 (unsigned long long)frames);
    return 1;
  }
  double maxDiff = 0.0;
  uint64_t mismatches = 0;
  const uint64_t samples = frames * wav.channels;
  for (uint64_t i = 0; i < samples; ++i) {
    const double diff = std::fabs((double)wavPcm[(size_t)i] - (double)aiffPcm[(size_t)i]);
    if (diff > maxDiff) {
      maxDiff = diff;
    }
    if (wavPcm[(size_t)i] != aiffPcm[(size_t)i]) {
      ++mismatches;
    }
  }
  std::printf("frames=%llu samples=%llu mismatches=%llu maxDiff=%.9g wavBits=%u aiffBits-rate=%u\n",
              (unsigned long long)frames, (unsigned long long)samples,
              (unsigned long long)mismatches, maxDiff, wav.bitsPerSample, aiff.sampleRate);
  return 0;
}

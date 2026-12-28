#pragma once

// Debug/test allocation counter. Release builds compile this out.

#include <atomic>
#include <cstdint>

#if defined(WEDDINGCUE_RT_ALLOC)
extern thread_local bool gRtAudioThread;
extern std::atomic<uint64_t> gRtAudioAllocs;

inline void rtAudioEnter() { gRtAudioThread = true; }
inline void rtAudioLeave() { gRtAudioThread = false; }
inline bool rtAudioActive() { return gRtAudioThread; }
inline uint64_t rtAudioAllocCount() {
  return gRtAudioAllocs.load(std::memory_order_relaxed);
}
inline void rtAudioAllocReset() {
  gRtAudioAllocs.store(0, std::memory_order_relaxed);
}
#else
inline void rtAudioEnter() {}
inline void rtAudioLeave() {}
inline bool rtAudioActive() { return false; }
inline uint64_t rtAudioAllocCount() { return 0; }
inline void rtAudioAllocReset() {}
#endif

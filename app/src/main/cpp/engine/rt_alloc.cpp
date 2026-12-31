#include "rt_alloc.hpp"

#if defined(WEDDINGCUE_RT_ALLOC)
#include <cstdlib>
#include <new>

thread_local bool gRtAudioThread = false;
std::atomic<uint64_t> gRtAudioAllocs{0};

static void countRtAlloc() {
  if (gRtAudioThread) {
    gRtAudioAllocs.fetch_add(1, std::memory_order_relaxed);
  }
}

extern "C" void* __real_malloc(std::size_t);
extern "C" void* __real_calloc(std::size_t, std::size_t);
extern "C" void* __real_realloc(void*, std::size_t);

extern "C" void* __wrap_malloc(std::size_t n) {
  countRtAlloc();
  return __real_malloc(n);
}

extern "C" void* __wrap_calloc(std::size_t n, std::size_t sz) {
  countRtAlloc();
  return __real_calloc(n, sz);
}

extern "C" void* __wrap_realloc(void* p, std::size_t n) {
  countRtAlloc();
  return __real_realloc(p, n);
}

void* operator new(std::size_t n) {
  countRtAlloc();
  if (void* p = __real_malloc(n == 0 ? 1 : n)) {
    return p;
  }
  throw std::bad_alloc();
}

void* operator new[](std::size_t n) { return operator new(n); }

void operator delete(void* p) noexcept { std::free(p); }
void operator delete[](void* p) noexcept { std::free(p); }
void operator delete(void* p, std::size_t) noexcept { std::free(p); }
void operator delete[](void* p, std::size_t) noexcept { std::free(p); }
#endif

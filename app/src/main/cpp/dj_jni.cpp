#include "dj_engine.h"

#include <jni.h>

#include <string>
#include <vector>

extern "C" int dj_stream_info(DjEngine engine, int* sample_rate, int* frames_per_burst,
                              int* performance_mode, int* sharing_mode, int* mmap, int* xrun_count);

namespace {

DjEngine asEngine(jlong handle) { return reinterpret_cast<DjEngine>(handle); }

std::string jstringToUtf8(JNIEnv* env, jstring value) {
  if (!value) {
    return {};
  }
  const char* chars = env->GetStringUTFChars(value, nullptr);
  if (!chars) {
    return {};
  }
  std::string out(chars);
  env->ReleaseStringUTFChars(value, chars);
  return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_weddingcue_engine_DjEngine_nativeCreate(JNIEnv*, jobject) {
  return reinterpret_cast<jlong>(dj_create());
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeDestroy(JNIEnv*, jobject, jlong handle) {
  if (handle != 0) {
    dj_destroy(asEngine(handle));
  }
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeStart(JNIEnv*, jobject, jlong handle) {
  return handle == 0 ? 0 : dj_start(asEngine(handle));
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeStop(JNIEnv*, jobject, jlong handle) {
  if (handle != 0) {
    dj_stop(asEngine(handle));
  }
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeLoad(JNIEnv* env, jobject, jlong handle,
                                                                   jint deck, jstring path) {
  if (handle == 0) {
    return 0;
  }
  const std::string utf = jstringToUtf8(env, path);
  return dj_load(asEngine(handle), deck, utf.c_str());
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeLoadWithAnalysis(
    JNIEnv* env, jobject, jlong handle, jint deck, jstring path, jfloat bpm, jint key, jfloat beatOffset) {
  if (handle == 0) {
    return 0;
  }
  const std::string utf = jstringToUtf8(env, path);
  return dj_load_with_analysis(asEngine(handle), deck, utf.c_str(), bpm, key, beatOffset);
}

JNIEXPORT jlong JNICALL Java_app_weddingcue_engine_DjEngine_nativeAiffOpen(JNIEnv* env, jobject, jstring path) {
  const std::string utf = jstringToUtf8(env, path);
  return reinterpret_cast<jlong>(dj_aiff_pcm_open(utf.c_str()));
}

JNIEXPORT jlongArray JNICALL Java_app_weddingcue_engine_DjEngine_nativeAiffInfo(JNIEnv* env, jobject, jlong handle) {
  int sampleRate = 0;
  int channels = 0;
  int64_t frames = 0;
  int64_t declared = 0;
  const int ok = dj_aiff_pcm_info(reinterpret_cast<void*>(handle), &sampleRate, &channels, &frames, &declared);
  jlong values[5] = {ok, sampleRate, channels, frames, declared};
  jlongArray out = env->NewLongArray(5);
  if (out) {
    env->SetLongArrayRegion(out, 0, 5, values);
  }
  return out;
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeAiffRead(JNIEnv* env, jobject, jlong handle,
                                                                        jfloatArray out, jint frames) {
  if (handle == 0 || !out || frames <= 0) {
    return 0;
  }
  const jsize cap = env->GetArrayLength(out);
  jfloat* samples = env->GetFloatArrayElements(out, nullptr);
  if (!samples) {
    return 0;
  }
  int channels = 0;
  dj_aiff_pcm_info(reinterpret_cast<void*>(handle), nullptr, &channels, nullptr, nullptr);
  if (channels < 1 || (jlong)frames * channels > cap) {
    env->ReleaseFloatArrayElements(out, samples, JNI_ABORT);
    return 0;
  }
  const int got = dj_aiff_pcm_read(reinterpret_cast<void*>(handle), samples, frames);
  env->ReleaseFloatArrayElements(out, samples, 0);
  return got;
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeAiffClose(JNIEnv*, jobject, jlong handle) {
  if (handle != 0) {
    dj_aiff_pcm_close(reinterpret_cast<void*>(handle));
  }
}

JNIEXPORT jstring JNICALL Java_app_weddingcue_engine_DjEngine_nativeCheckPlayable(JNIEnv* env, jobject,
                                                                               jstring path) {
  const std::string utf = jstringToUtf8(env, path);
  char reason[160] = {};
  const int ok = dj_check_playable(utf.c_str(), reason, (int)sizeof(reason));
  if (ok == 1) {
    return env->NewStringUTF("");
  }
  return env->NewStringUTF(reason[0] ? reason : "unplayable");
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeAnalyzeFile(
    JNIEnv* env, jobject, jstring path, jfloatArray bpm, jintArray key, jfloatArray beatOffset) {
  const std::string utf = jstringToUtf8(env, path);
  float bpmValue = 0;
  int keyValue = -1;
  float offsetValue = 0;
  const int ok = dj_analyze_file(utf.c_str(), &bpmValue, &keyValue, &offsetValue);
  if (bpm && env->GetArrayLength(bpm) > 0) {
    env->SetFloatArrayRegion(bpm, 0, 1, &bpmValue);
  }
  if (key && env->GetArrayLength(key) > 0) {
    env->SetIntArrayRegion(key, 0, 1, &keyValue);
  }
  if (beatOffset && env->GetArrayLength(beatOffset) > 0) {
    env->SetFloatArrayRegion(beatOffset, 0, 1, &offsetValue);
  }
  return ok;
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeUnload(JNIEnv*, jobject, jlong handle,
                                                                     jint deck) {
  if (handle != 0) {
    dj_unload(asEngine(handle), deck);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativePlay(JNIEnv*, jobject, jlong handle,
                                                                   jint deck, jint playing) {
  if (handle != 0) {
    dj_play(asEngine(handle), deck, playing);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSeek(JNIEnv*, jobject, jlong handle,
                                                                   jint deck, jdouble seconds) {
  if (handle != 0) {
    dj_seek(asEngine(handle), deck, seconds);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetCue(JNIEnv*, jobject, jlong handle,
                                                                     jint deck) {
  if (handle != 0) {
    dj_set_cue(asEngine(handle), deck);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeJumpCue(JNIEnv*, jobject, jlong handle,
                                                                      jint deck) {
  if (handle != 0) {
    dj_jump_cue(asEngine(handle), deck);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetHotcue(JNIEnv*, jobject, jlong handle,
                                                                        jint deck, jint index,
                                                                        jdouble seconds) {
  if (handle != 0) {
    dj_set_hotcue(asEngine(handle), deck, index, seconds);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeJumpHotcue(JNIEnv*, jobject, jlong handle,
                                                                         jint deck, jint index) {
  if (handle != 0) {
    dj_jump_hotcue(asEngine(handle), deck, index);
  }
}

JNIEXPORT jdouble JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetHotcue(JNIEnv*, jobject, jlong handle,
                                                                           jint deck, jint index) {
  return handle == 0 ? -1.0 : dj_get_hotcue(asEngine(handle), deck, index);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeClearHotcue(JNIEnv*, jobject, jlong handle,
                                                                          jint deck, jint index) {
  if (handle != 0) {
    dj_clear_hotcue(asEngine(handle), deck, index);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetLoop(JNIEnv*, jobject, jlong handle,
                                                                      jint deck, jint enabled, jfloat bars) {
  if (handle != 0) {
    dj_set_loop(asEngine(handle), deck, enabled, bars);
  }
}

JNIEXPORT jdouble JNICALL Java_app_weddingcue_engine_DjEngine_nativeLoopStart(JNIEnv*, jobject, jlong handle,
                                                                           jint deck) {
  return handle == 0 ? 0.0 : dj_loop_start(asEngine(handle), deck);
}

JNIEXPORT jdouble JNICALL Java_app_weddingcue_engine_DjEngine_nativeLoopEnd(JNIEnv*, jobject, jlong handle,
                                                                         jint deck) {
  return handle == 0 ? 0.0 : dj_loop_end(asEngine(handle), deck);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetRate(JNIEnv*, jobject, jlong handle,
                                                                      jint deck, jfloat rate) {
  if (handle != 0) {
    dj_set_rate(asEngine(handle), deck, rate);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetKeylock(JNIEnv*, jobject, jlong handle,
                                                                         jint deck, jint enabled) {
  if (handle != 0) {
    dj_set_keylock(asEngine(handle), deck, enabled);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetEq(JNIEnv*, jobject, jlong handle,
                                                                    jint deck, jfloat lowDb, jfloat midDb,
                                                                    jfloat highDb) {
  if (handle != 0) {
    dj_set_eq(asEngine(handle), deck, lowDb, midDb, highDb);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetFilter(JNIEnv*, jobject, jlong handle,
                                                                        jint deck, jfloat amount) {
  if (handle != 0) {
    dj_set_filter(asEngine(handle), deck, amount);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetGain(JNIEnv*, jobject, jlong handle,
                                                                      jint deck, jfloat linear) {
  if (handle != 0) {
    dj_set_gain(asEngine(handle), deck, linear);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetFader(JNIEnv*, jobject, jlong handle,
                                                                       jint deck, jfloat linear) {
  if (handle != 0) {
    dj_set_fader(asEngine(handle), deck, linear);
  }
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetOutputDevice(JNIEnv*, jobject,
                                                                              jlong handle, jint deviceId) {
  return handle == 0 ? 0 : dj_set_output_device(asEngine(handle), deviceId);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetXfader(JNIEnv*, jobject, jlong handle,
                                                                        jfloat x) {
  if (handle != 0) {
    dj_set_xfader(asEngine(handle), x);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeSetMaster(JNIEnv*, jobject, jlong handle,
                                                                        jfloat linear) {
  if (handle != 0) {
    dj_set_master(asEngine(handle), linear);
  }
}

JNIEXPORT jfloat JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetBpm(JNIEnv*, jobject, jlong handle,
                                                                       jint deck) {
  return handle == 0 ? 0.f : dj_get_bpm(asEngine(handle), deck);
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetKey(JNIEnv*, jobject, jlong handle,
                                                                     jint deck) {
  return handle == 0 ? -1 : dj_get_key(asEngine(handle), deck);
}

JNIEXPORT jfloat JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetBeatOffset(JNIEnv*, jobject,
                                                                              jlong handle, jint deck) {
  return handle == 0 ? 0.f : dj_get_beat_offset(asEngine(handle), deck);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeNudgeGrid(JNIEnv*, jobject, jlong handle,
                                                                        jint deck, jfloat seconds) {
  if (handle != 0) {
    dj_nudge_grid(asEngine(handle), deck, seconds);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeBeatJump(JNIEnv*, jobject, jlong handle,
                                                                       jint deck, jint beats) {
  if (handle != 0) {
    dj_beat_jump(asEngine(handle), deck, beats);
  }
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeWaveformBins(JNIEnv*, jobject) {
  return dj_waveform_bins();
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeWaveformCopy(
    JNIEnv* env, jobject, jlong handle, jint deck, jfloatArray minOut, jfloatArray maxOut, jint bins) {
  if (handle == 0 || !minOut || !maxOut || bins <= 0) {
    return 0;
  }
  const jsize minLen = env->GetArrayLength(minOut);
  const jsize maxLen = env->GetArrayLength(maxOut);
  const int n = bins < minLen && bins < maxLen ? bins : (minLen < maxLen ? minLen : maxLen);
  if (n <= 0) {
    return 0;
  }
  std::vector<float> mins(static_cast<size_t>(n));
  std::vector<float> maxs(static_cast<size_t>(n));
  const int copied = dj_waveform_copy(asEngine(handle), deck, mins.data(), maxs.data(), n);
  if (copied > 0) {
    env->SetFloatArrayRegion(minOut, 0, copied, mins.data());
    env->SetFloatArrayRegion(maxOut, 0, copied, maxs.data());
  }
  return copied;
}

JNIEXPORT jdouble JNICALL Java_app_weddingcue_engine_DjEngine_nativePosition(JNIEnv*, jobject, jlong handle,
                                                                          jint deck) {
  return handle == 0 ? 0.0 : dj_position(asEngine(handle), deck);
}

JNIEXPORT jdouble JNICALL Java_app_weddingcue_engine_DjEngine_nativeDuration(JNIEnv*, jobject, jlong handle,
                                                                          jint deck) {
  return handle == 0 ? 0.0 : dj_duration(asEngine(handle), deck);
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativePlaying(JNIEnv*, jobject, jlong handle,
                                                                      jint deck) {
  return handle == 0 ? 0 : dj_playing(asEngine(handle), deck);
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeLoaded(JNIEnv*, jobject, jlong handle,
                                                                     jint deck) {
  return handle == 0 ? 0 : dj_loaded(asEngine(handle), deck);
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeSourceLost(JNIEnv*, jobject, jlong handle,
                                                                         jint deck) {
  return handle == 0 ? 0 : dj_source_lost(asEngine(handle), deck);
}

JNIEXPORT jint JNICALL Java_app_weddingcue_engine_DjEngine_nativeSourceLostReason(JNIEnv*, jobject,
                                                                               jlong handle, jint deck) {
  return handle == 0 ? 0 : dj_source_lost_reason(asEngine(handle), deck);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeDebugInjectReadFailure(
    JNIEnv*, jobject, jlong handle, jint deck, jdouble seconds) {
  if (handle != 0) {
    dj_debug_inject_read_failure(asEngine(handle), deck, seconds);
  }
}

JNIEXPORT jstring JNICALL Java_app_weddingcue_engine_DjEngine_nativeLastError(JNIEnv* env, jobject) {
  const char* err = dj_last_error();
  return env->NewStringUTF(err ? err : "");
}

JNIEXPORT jfloat JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetMeter(JNIEnv*, jobject, jlong handle,
                                                                         jint deck) {
  return handle == 0 ? 0.f : dj_get_meter(asEngine(handle), deck);
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeGetLevel(JNIEnv* env, jobject, jlong handle,
                                                                       jint deck, jfloatArray loudnessDb,
                                                                       jfloatArray peakDb) {
  float loud = -100.f;
  float peak = -100.f;
  if (handle != 0) {
    dj_get_level(asEngine(handle), deck, &loud, &peak);
  }
  if (loudnessDb && env->GetArrayLength(loudnessDb) > 0) {
    env->SetFloatArrayRegion(loudnessDb, 0, 1, &loud);
  }
  if (peakDb && env->GetArrayLength(peakDb) > 0) {
    env->SetFloatArrayRegion(peakDb, 0, 1, &peak);
  }
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeRtAllocReset(JNIEnv*, jobject) {
  extern void dj_rt_alloc_reset(void);
  dj_rt_alloc_reset();
}

JNIEXPORT jlong JNICALL Java_app_weddingcue_engine_DjEngine_nativeRtAllocCount(JNIEnv*, jobject) {
  extern uint64_t dj_rt_alloc_count(void);
  return (jlong)dj_rt_alloc_count();
}

JNIEXPORT void JNICALL Java_app_weddingcue_engine_DjEngine_nativeGapReset(JNIEnv*, jobject, jlong handle) {
  extern void dj_gap_reset(DjEngine);
  if (handle != 0) {
    dj_gap_reset(asEngine(handle));
  }
}

JNIEXPORT jintArray JNICALL Java_app_weddingcue_engine_DjEngine_nativeGapGet(JNIEnv* env, jobject,
                                                                          jlong handle) {
  extern void dj_gap_get(DjEngine, uint32_t*, int*, int*);
  uint32_t maxUs = 0;
  int over12 = 0, over24 = 0;
  if (handle != 0) {
    dj_gap_get(asEngine(handle), &maxUs, &over12, &over24);
  }
  jint vals[3] = {(jint)maxUs, over12, over24};
  jintArray out = env->NewIntArray(3);
  if (out) {
    env->SetIntArrayRegion(out, 0, 3, vals);
  }
  return out;
}

JNIEXPORT jintArray JNICALL Java_app_weddingcue_engine_DjEngine_nativeStreamInfo(JNIEnv* env, jobject,
                                                                              jlong handle) {
  int sampleRate = 0;
  int framesPerBurst = 0;
  int performanceMode = 0;
  int sharingMode = 0;
  int mmap = 0;
  int xruns = -1;
  const int ok = handle == 0 ? 0
                             : dj_stream_info(asEngine(handle), &sampleRate, &framesPerBurst,
                                              &performanceMode, &sharingMode, &mmap, &xruns);
  jint values[7] = {ok, sampleRate, framesPerBurst, performanceMode, sharingMode, mmap, xruns};
  jintArray out = env->NewIntArray(7);
  if (out) {
    env->SetIntArrayRegion(out, 0, 7, values);
  }
  return out;
}

}  // extern "C"

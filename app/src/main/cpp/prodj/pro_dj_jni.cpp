#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <utility>
#include <vector>

#include "essentia_adapter.h"
#include "oboe_controller.h"
#include "rubberband_adapter.h"

#define LOG_TAG "PapyDjProDj"
namespace {
std::mutex g_oboe_mutex;
papydj::prodj::OboeController g_oboe;
std::mutex g_stretch_mutex;
std::unordered_map<jlong, std::unique_ptr<papydj::prodj::StretchProcessor>> g_stretchers;
jlong g_next_handle = 1;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeBackendFlags(JNIEnv*, jobject) {
  // Bits: Oboe=1, Essentia=2, Rubber Band=4. All three are linked in this target.
  return 7;
}
extern "C" JNIEXPORT jobject JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeAnalyzeEssentia(
    JNIEnv* env, jobject, jfloatArray pcm, jint sample_rate) {
  if (!pcm || sample_rate < 8000 || sample_rate > 96000) return nullptr;
  const jsize n = env->GetArrayLength(pcm);
  if (n < sample_rate) return nullptr;
  std::vector<float> samples(static_cast<size_t>(n));
  env->GetFloatArrayRegion(pcm, 0, n, samples.data());
  if (env->ExceptionCheck()) return nullptr;
  papydj::prodj::EssentiaResult r;
  if (!papydj::prodj::AnalyzeEssentia(samples, sample_rate, &r)) return nullptr;

  jclass cls = env->FindClass("com/nexamusic/music/prodj/EssentiaAnalysis");
  if (!cls) return nullptr;
  // Kotlin data class constructor: (Double, Double, DoubleArray, String, String, Double, Int, Double).
  jmethodID ctor = env->GetMethodID(cls, "<init>", "(DD[DLjava/lang/String;Ljava/lang/String;DID)V");
  if (!ctor) return nullptr;
  jdoubleArray beats = env->NewDoubleArray(static_cast<jsize>(r.beats.size()));
  if (!beats) return nullptr;
  if (!r.beats.empty()) env->SetDoubleArrayRegion(beats, 0, static_cast<jsize>(r.beats.size()), r.beats.data());
  jstring key = env->NewStringUTF(r.key.c_str());
  jstring scale = env->NewStringUTF(r.scale.c_str());
  jobject result = env->NewObject(cls, ctor, r.bpm, r.beat_confidence, beats, key, scale,
                                  r.key_confidence, sample_rate, r.duration);
  env->DeleteLocalRef(beats); env->DeleteLocalRef(key); env->DeleteLocalRef(scale);
  return result;
}
extern "C" JNIEXPORT jlong JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeCreateStretcher(
    JNIEnv*, jobject, jint rate, jint channels, jdouble ratio, jdouble pitch) {
  auto p = std::make_unique<papydj::prodj::StretchProcessor>(rate, channels, ratio, pitch);
  if (!p->valid()) return 0;
  std::lock_guard<std::mutex> lock(g_stretch_mutex);
  const jlong id = g_next_handle++;
  g_stretchers.emplace(id, std::move(p));
  return id;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeSetStretcherRatio(
    JNIEnv*, jobject, jlong id, jdouble ratio, jdouble pitch) {
  std::lock_guard<std::mutex> lock(g_stretch_mutex);
  auto it = g_stretchers.find(id);
  return it != g_stretchers.end() && it->second->setRatios(ratio, pitch);
}
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeProcessStretcher(
    JNIEnv* env, jobject, jlong id, jfloatArray pcm, jboolean final_block) {
  if (!pcm) return nullptr;
  const jsize n = env->GetArrayLength(pcm);
  if (n <= 0) return env->NewFloatArray(0);
  std::vector<float> input(static_cast<size_t>(n));
  env->GetFloatArrayRegion(pcm, 0, n, input.data());
  if (env->ExceptionCheck()) return nullptr;
  std::vector<float> output;
  {
    std::lock_guard<std::mutex> lock(g_stretch_mutex);
    auto it = g_stretchers.find(id);
    if (it == g_stretchers.end()) return nullptr;
    output = it->second->process(input.data(), input.size(), final_block);
  }
  jfloatArray result = env->NewFloatArray(static_cast<jsize>(output.size()));
  if (result && !output.empty()) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(output.size()), output.data());
  return result;
}
extern "C" JNIEXPORT void JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeDestroyStretcher(JNIEnv*, jobject, jlong id) {
  std::lock_guard<std::mutex> lock(g_stretch_mutex);
  g_stretchers.erase(id);
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeOpenOboe(
    JNIEnv*, jobject, jint rate, jint channels, jboolean input) {
  std::lock_guard<std::mutex> lock(g_oboe_mutex);
  return g_oboe.open(rate, channels, input);
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeStartOboe(JNIEnv*, jobject) {
  std::lock_guard<std::mutex> lock(g_oboe_mutex);
  return g_oboe.start();
}
extern "C" JNIEXPORT void JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeStopOboe(JNIEnv*, jobject) {
  std::lock_guard<std::mutex> lock(g_oboe_mutex);
  g_oboe.stop();
}
extern "C" JNIEXPORT void JNICALL
Java_com_nexamusic_music_prodj_ProDjNative_nativeCloseOboe(JNIEnv*, jobject) {
  std::lock_guard<std::mutex> lock(g_oboe_mutex);
  g_oboe.close();
}

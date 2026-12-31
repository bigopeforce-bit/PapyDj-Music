#include "essentia_adapter.h"

#include <algorithm>
#include <cmath>
#include <mutex>

#include <essentia/algorithmfactory.h>
#include <essentia/essentia.h>

namespace papydj::prodj {
namespace {
std::once_flag g_init;
void EnsureEssentia() {
  std::call_once(g_init, [] { essentia::init(); });
}
}

bool AnalyzeEssentia(const std::vector<float>& mono, int sample_rate, EssentiaResult* out) {
  if (!out || mono.size() < static_cast<size_t>(sample_rate) ||
      sample_rate < 8000 || sample_rate > 96000) return false;
  for (float v : mono) if (!std::isfinite(v)) return false;
  EnsureEssentia();

  try {
    using essentia::Real;
    std::vector<Real> signal(mono.begin(), mono.end());
    EssentiaResult result;
    result.duration = static_cast<double>(signal.size()) / sample_rate;

    // Standard-mode algorithms execute synchronously. This function is called only from
    // a worker thread; never from Oboe or Media3 audio callbacks.
    essentia::standard::AlgorithmFactory& factory = essentia::standard::AlgorithmFactory::instance();

    essentia::standard::Algorithm* rhythm = factory.create(
        "RhythmExtractor2013", "method", std::string("multifeature"),
        "minTempo", Real(50.0), "maxTempo", Real(220.0));
    std::vector<Real> ticks, estimates;
    Real bpm = 0.0, confidence = 0.0;
    rhythm->input("signal").set(signal);
    rhythm->output("ticks").set(ticks);
    rhythm->output("confidence").set(confidence);
    rhythm->output("bpm").set(bpm);
    rhythm->output("estimates").set(estimates);
    rhythm->compute();
    delete rhythm;

    essentia::standard::Algorithm* key = factory.create("KeyExtractor");
    std::string key_name, scale;
    Real strength = 0.0;
    key->input("audio").set(signal);
    key->output("key").set(key_name);
    key->output("scale").set(scale);
    key->output("strength").set(strength);
    key->compute();
    delete key;

    result.bpm = std::isfinite(bpm) ? bpm : 0.0;
    result.beat_confidence = std::clamp(static_cast<double>(confidence), 0.0, 1.0);
    result.beats.assign(ticks.begin(), ticks.end());
    result.key = key_name;
    result.scale = scale;
    result.key_confidence = std::clamp(static_cast<double>(strength), 0.0, 1.0);
    *out = std::move(result);
    return true;
  } catch (...) {
    return false;
  }
}
}

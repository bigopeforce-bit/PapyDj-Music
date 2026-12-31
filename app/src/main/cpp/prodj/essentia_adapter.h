#pragma once
#include <string>
#include <vector>

namespace papydj::prodj {
struct EssentiaResult {
  double bpm = 0.0;
  double beat_confidence = 0.0;
  std::vector<double> beats;
  std::string key;
  std::string scale;
  double key_confidence = 0.0;
  double duration = 0.0;
};
bool AnalyzeEssentia(const std::vector<float>& mono, int sample_rate, EssentiaResult* out);
}

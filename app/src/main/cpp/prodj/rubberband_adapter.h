#pragma once
#include <memory>
#include <vector>
#include <rubberband/RubberBandStretcher.h>

namespace papydj::prodj {
class StretchProcessor {
 public:
  StretchProcessor(int sample_rate, int channels, double time_ratio, double pitch_scale);
  bool valid() const;
  bool setRatios(double time_ratio, double pitch_scale);
  std::vector<float> process(const float* interleaved, size_t sample_count, bool final_block);
 private:
  int sample_rate_;
  int channels_;
  std::unique_ptr<RubberBand::RubberBandStretcher> stretcher_;
};
}

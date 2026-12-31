#include "rubberband_adapter.h"
#include <algorithm>
#include <cmath>

namespace papydj::prodj {
StretchProcessor::StretchProcessor(int rate, int channels, double time_ratio, double pitch_scale)
    : sample_rate_(rate), channels_(channels) {
  if (rate < 8000 || rate > 192000 || channels < 1 || channels > 2 ||
      !std::isfinite(time_ratio) || !std::isfinite(pitch_scale) ||
      time_ratio < 0.5 || time_ratio > 2.0 || pitch_scale < 0.5 || pitch_scale > 2.0) return;
  auto options = RubberBand::RubberBandStretcher::OptionProcessRealTime |
                 RubberBand::RubberBandStretcher::OptionEngineFiner |
                 RubberBand::RubberBandStretcher::OptionThreadingNever;
  stretcher_ = std::make_unique<RubberBand::RubberBandStretcher>(
      static_cast<size_t>(rate), static_cast<size_t>(channels), options, time_ratio, pitch_scale);
}
bool StretchProcessor::valid() const { return static_cast<bool>(stretcher_); }
bool StretchProcessor::setRatios(double time_ratio, double pitch_scale) {
  if (!stretcher_ || !std::isfinite(time_ratio) || !std::isfinite(pitch_scale) ||
      time_ratio < 0.5 || time_ratio > 2.0 || pitch_scale < 0.5 || pitch_scale > 2.0) return false;
  stretcher_->setTimeRatio(time_ratio);
  stretcher_->setPitchScale(pitch_scale);
  return true;
}
std::vector<float> StretchProcessor::process(const float* input, size_t count, bool final_block) {
  if (!stretcher_ || !input || count == 0 || count % static_cast<size_t>(channels_) != 0) return {};
  const size_t frames = count / static_cast<size_t>(channels_);
  std::vector<std::vector<float>> planar(channels_, std::vector<float>(frames));
  std::vector<const float*> in_ptrs(channels_);
  std::vector<float*> out_ptrs(channels_);
  for (int c = 0; c < channels_; ++c) {
    for (size_t f = 0; f < frames; ++f) planar[c][f] = input[f * channels_ + c];
    in_ptrs[c] = planar[c].data();
  }
  stretcher_->process(in_ptrs.data(), frames, final_block);
  const int available = stretcher_->available();
  if (available <= 0) return {};
  std::vector<std::vector<float>> output(channels_, std::vector<float>(static_cast<size_t>(available)));
  for (int c = 0; c < channels_; ++c) out_ptrs[c] = output[c].data();
  const size_t received = stretcher_->retrieve(out_ptrs.data(), static_cast<size_t>(available));
  std::vector<float> interleaved(received * static_cast<size_t>(channels_));
  for (size_t f = 0; f < received; ++f)
    for (int c = 0; c < channels_; ++c)
      interleaved[f * channels_ + c] = output[c][f];
  return interleaved;
}
}

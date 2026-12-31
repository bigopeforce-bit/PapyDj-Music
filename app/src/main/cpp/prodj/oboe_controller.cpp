#include "oboe_controller.h"
#include <algorithm>
#include <cstring>

namespace papydj::prodj {
bool OboeController::open(int rate, int channels, bool input) {
  close();
  input_ = input;
  oboe::AudioStreamBuilder builder;
  builder.setDirection(input ? oboe::Direction::Input : oboe::Direction::Output)
      ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
      ->setSharingMode(oboe::SharingMode::Shared)
      ->setFormat(oboe::AudioFormat::Float)
      ->setChannelCount(channels)
      ->setSampleRate(rate)
      ->setDataCallback(this)
      ->setErrorCallback(this);
  return builder.openStream(stream_) == oboe::Result::OK && stream_;
}
bool OboeController::start() {
  return stream_ && stream_->requestStart() == oboe::Result::OK;
}
void OboeController::stop() {
  if (stream_) stream_->requestStop();
}
void OboeController::close() {
  if (stream_) {
    stream_->stop();
    stream_->close();
    stream_.reset();
  }
}
bool OboeController::isOpen() const { return static_cast<bool>(stream_); }
oboe::DataCallbackResult OboeController::onAudioReady(
    oboe::AudioStream*, void* audio_data, int32_t frames) {
  // Minimal bounded callback: input is currently discarded; output is silent by default.
  // Production routing must connect preallocated lock-free ring buffers here. No allocation,
  // mutex, JNI, Kotlin, logging, disk, network, analysis or time-stretch is allowed here.
  if (!input_ && audio_data && frames > 0) {
    const int channels = stream_ ? stream_->getChannelCount() : 2;
    std::memset(audio_data, 0, static_cast<size_t>(frames) * channels * sizeof(float));
  }
  return oboe::DataCallbackResult::Continue;
}
void OboeController::onErrorAfterClose(oboe::AudioStream*, oboe::Result) {
  stream_.reset();
}
}

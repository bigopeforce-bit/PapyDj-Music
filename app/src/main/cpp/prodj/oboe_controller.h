#pragma once
#include <memory>
#include <oboe/Oboe.h>

namespace papydj::prodj {
class OboeController final : public oboe::AudioStreamDataCallback,
                             public oboe::AudioStreamErrorCallback {
 public:
  bool open(int sample_rate, int channels, bool input);
  bool start();
  void stop();
  void close();
  bool isOpen() const;
  oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void*, int32_t) override;
  void onErrorAfterClose(oboe::AudioStream*, oboe::Result) override;
 private:
  std::shared_ptr<oboe::AudioStream> stream_;
  bool input_ = false;
};
}

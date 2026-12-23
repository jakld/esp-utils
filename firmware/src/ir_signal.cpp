#include "ir_signal.h"

namespace {
constexpr size_t kMaxEntries = 1200;        // Over all frames of a signal.
constexpr uint32_t kMaxEntryUs = 500000;
constexpr uint32_t kMaxMarkUs = 30000;      // Protects the IR LED from long bursts.
constexpr uint32_t kMaxFrameUs = 1500000;

bool readTimings(JsonArrayConst in, std::vector<uint32_t> &out, size_t &budget) {
  if (in.size() > budget || in.size() % 2 != 0) return false;
  budget -= in.size();
  out.reserve(in.size());
  uint32_t total = 0;
  for (JsonVariantConst v : in) {
    if (!v.is<uint32_t>()) return false;
    const uint32_t us = v.as<uint32_t>();
    const bool mark = out.size() % 2 == 0;
    if (us == 0 || us > (mark ? kMaxMarkUs : kMaxEntryUs)) return false;
    total += us;
    if (total > kMaxFrameUs) return false;
    out.push_back(us);
  }
  return true;
}
}  // namespace

std::shared_ptr<IrSignal> IrSignal::parse(JsonObjectConst in, const char *&error) {
  auto signal = std::make_shared<IrSignal>();
  signal->carrierHz = in["hz"] | 38000;
  const int duty = in["duty"] | 33;
  const int minRepeats = in["min"] | 0;
  const auto frames = in["frames"].as<JsonArrayConst>();
  error = "bad_signal";
  if (signal->carrierHz < 20000 || signal->carrierHz > 60000) return nullptr;
  if (duty < 10 || duty > 50 || minRepeats < 0 || minRepeats > 10) return nullptr;
  if (frames.size() < 1 || frames.size() > 4) return nullptr;
  signal->duty = duty / 100.0f;
  signal->minRepeats = minRepeats;
  signal->tag = in["tag"] | 0u;
  size_t budget = kMaxEntries;
  for (JsonObjectConst f : frames) {
    IrFrame frame;
    if (!readTimings(f["once"], frame.once, budget) || frame.once.empty()) return nullptr;
    if (!readTimings(f["rep"], frame.repeat, budget)) return nullptr;
    signal->frames.push_back(std::move(frame));
  }
  error = nullptr;
  return signal;
}

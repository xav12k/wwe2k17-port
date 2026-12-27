// wwe2k17 - startup diagnostic: writes the raw bytes of every spot in the game's code range that no generated
// function covers to <files>/logs/code_gaps.bin, so function starts can be chosen offline from the real instructions.
// Format: repeated { u32 guest_addr (little endian), u32 length, bytes (as in guest memory, big endian) }.
#pragma once

#include <rex/logging.h>
#include <rex/runtime.h>

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>

namespace wwe2k17 {

inline void DumpCodeGaps(rex::Runtime* runtime) {
  static const uint32_t kRanges[][2] = {
#include "code_gap_ranges.inc"
  };
  const char* dir = std::getenv("WWE2K14_FILES_DIR");
  std::string path = std::string(dir ? dir : ".") + "/logs/code_gaps.bin";
  FILE* f = std::fopen(path.c_str(), "wb");
  if (!f) {
    REXLOG_WARN("[wwe2k17] cannot write {}", path);
    return;
  }
  auto* memory = runtime->memory();
  size_t total = 0;
  for (const auto& r : kRanges) {
    uint32_t hdr[2] = {r[0], r[1] - r[0]};
    std::fwrite(hdr, 4, 2, f);
    std::fwrite(memory->TranslateVirtual<const uint8_t*>(r[0]), 1, hdr[1], f);
    total += hdr[1];
  }
  std::fclose(f);
  REXLOG_INFO("[wwe2k17] wrote {} bytes of uncovered code to {}", total, path);
}

// The whole loaded image (code and data, 0x82000000 up) as one raw file: <files>/logs/image.bin. For offline study of the
// game's data tables and strings. Written once (skipped when it already exists).
inline void DumpImage(rex::Runtime* runtime, uint32_t base, uint32_t size) {
  const char* dir = std::getenv("WWE2K14_FILES_DIR");
  std::string path = std::string(dir ? dir : ".") + "/logs/image.bin";
  if (FILE* e = std::fopen(path.c_str(), "rb")) {
    std::fclose(e);
    return;
  }
  FILE* f = std::fopen(path.c_str(), "wb");
  if (!f) return;
  std::fwrite(runtime->memory()->TranslateVirtual<const uint8_t*>(base), 1, size, f);
  std::fclose(f);
  REXLOG_INFO("[wwe2k17] wrote the {} byte image at 0x{:08X} to {}", size, base, path);
}

}  // namespace wwe2k17

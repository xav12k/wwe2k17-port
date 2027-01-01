// wwe2k17: counts the game's frames so the phone launcher's FPS overlay (FpsOverlay.java) can show the frame rate.
// VdSwap marks the end of every guest frame; the override counts it and then runs ReXGlue's own VdSwap. Same
// arrangement as kernel_overrides.h in an earlier port.
#pragma once

#include <sys/mman.h>
#include <rex/hook.h>
#include <rex/cvar.h>
#include <rex/logging.h>

#include "android_perf.h"
#include "android_heat.h"
#include "android_perf_hint.h"
#include "tn/half2_hooks.h"  // the ported WWE 2K14 D3D layer (TRUE NATIVE): its hooks of the game's Direct3D library
#include "tn/d3d_owned.h"
#include "tn/blackbox.h"
#include "tn/gpu_wait_rest.h"  // heat fix: a thread waiting for the GPU rests instead of spinning (idea from WWE2K17iOS)
#include <chrono>
#include <string>
#include "thread_stats.h"
#include <rex/system/xtypes.h>

#include <rex/memory/utils.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <string>
#include <cstdint>
#include <cstring>
#include <string>

namespace rex::kernel::xboxkrnl {
// ReXGlue's implementation (exported by rexruntime, not in the public headers); signature must match exactly.
void VdSwap_entry(mapped_void buffer_ptr, mapped_void fetch_ptr, mapped_void unk2, mapped_void unk3,
                  mapped_void unk4, mapped_u32 frontbuffer_ptr, mapped_u32 texture_format_ptr,
                  mapped_u32 color_space_ptr, mapped_u32 width, mapped_u32 height);
}  // namespace rex::kernel::xboxkrnl

REXCVAR_DEFINE_BOOL(wwe2k17_entrance_60, false, "wwe2k17",
                    "Test: ask the game for 60 fps in entrances and cutscenes (it asks for 30 there)");
REXCVAR_DEFINE_BOOL(wwe2k17_dt_patch, true, "wwe2k17",
                    "The game's per-frame time step (the game's frame-rate block at 0x837C4710) follows the real frame time, so "
                    "the game's speed does not drop when the frame rate does");

REXCVAR_DEFINE_BOOL(wwe2k17_dynres, false, "wwe2k17",
                    "Dynamic resolution: lowers the draw height (gpu_native_truth_draw_height) when the game misses its "
                    "frame rate and raises it again when there is room, up to wwe2k17_dynres_max");
REXCVAR_DEFINE_INT32(wwe2k17_dynres_max, 720, "wwe2k17",
                     "Dynamic resolution: the highest draw height (the launcher's resolution choice)")
    .range(360, 1440);

namespace wwe2k17 {

inline std::atomic<uint64_t> g_frames{0};

// The game's frame-rate block (found by the same routine WWE '12 has, "set 30 fps mode" sub_82A64AD0 / "back to 60"
// sub_82A64B70): at 0x837C4710 +28 = step in seconds (1/60 or 1/30), +32 = fps as float, +36 = frame length in ms,
// +60 = step * 60 (1.0 at 60, 2.0 at 30), +64 = 1/(step * 60). The game advances everything by that step once per
// frame, so below 60 FPS it slows down. With the patch on the floats follow the real frame time (smoothed,
// 1/60 .. 1/12 s), so the speed stays 100%. The integer fields (+8 fps, +40 ms) stay as the game sets them.
inline bool g_dt_failed = false;
inline void FollowFrameTime(uint64_t n) {
  constexpr uint32_t kBlock = 0x837C4710u;
  using clock = std::chrono::steady_clock;
  static clock::time_point last = clock::now();
  static double ema = 1.0 / 60.0;
  const auto now = clock::now();
  const double dt = std::chrono::duration<double>(now - last).count();
  last = now;
  if (n < 30) return;
  ema += 0.3 * (std::clamp(dt, 1.0 / 60.0, 1.0 / 12.0) - ema);
  uint8_t* host = REX_KERNEL_MEMORY()->TranslateVirtual<uint8_t*>(kBlock);
  static bool unlocked = false;
  if (!unlocked) {  // make sure the page can be written (read-only data crashed the first version of this patch)
    unlocked = true;
    const uintptr_t page = reinterpret_cast<uintptr_t>(host) & ~uintptr_t(0xFFF);
    if (mprotect(reinterpret_cast<void*>(page), 0x2000, PROT_READ | PROT_WRITE) != 0) {
      REXLOG_INFO("[wwe2k17][dt] could not unlock the frame block, speed fix disabled");
      g_dt_failed = true;
    }
  }
  if (g_dt_failed) return;
  auto put = [&](uint32_t off, float v) {
    uint32_t bits;
    std::memcpy(&bits, &v, 4);
    rex::memory::store_and_swap<uint32_t>(host + off, bits);
  };
  put(28, float(ema));
  put(32, float(1.0 / ema));
  put(36, float(ema * 1000.0));
  put(60, float(ema * 60.0));
  put(64, float(1.0 / (ema * 60.0)));
  if (n % 900 == 0) REXLOG_INFO("[wwe2k17][dt] frame {}: game step set to {:.2f} ms ({:.1f} fps)", n, ema * 1000.0, 1.0 / ema);
}

// Dynamic resolution. Every 30 frames the average frame time (limiter wait included) is compared with the frame
// time the game is aiming for: more than 12% over steps the draw height down one notch, five calm seconds in a row
// (after a step down: ten) step it up one. Loading screens and pauses (frames over 250 ms) are ignored.
// The heat guard (android_heat.h) takes steps off the top, also when dynamic resolution is off.
inline void DynResTick(uint64_t n, uint32_t game_fps) {
  static int heat_was = 0;
  const int heat_steps = heat::Steps();
  const bool dynres = REXCVAR_GET(wwe2k17_dynres);
  if (!dynres && heat_steps == heat_was) return;
  using clock = std::chrono::steady_clock;
  static clock::time_point last = clock::now();
  static double sum = 0.0;
  static int count = 0, calm = 0, need_calm = 5, notch = -1;
  static const int kSteps[] = {360, 450, 540, 630, 720, 900, 1080, 1440};
  constexpr int kStepCount = int(sizeof(kSteps) / sizeof(kSteps[0]));
  const auto now = clock::now();
  const double dt = std::chrono::duration<double>(now - last).count();
  last = now;
  if (dynres && (n < 300 || dt > 0.25)) return;  // warm-up (pipelines are being built) and pauses
  sum += dt;
  if (dynres && ++count < 30) return;
  const double avg = dynres ? sum / count : dt;
  sum = 0.0;
  count = 0;
  const int max_h = REXCVAR_GET(wwe2k17_dynres_max);
  int top = 0;  // the highest allowed notch
  for (int i = 0; i < kStepCount; ++i) if (kSteps[i] <= max_h) top = i;
  if (notch < 0 || notch > top) notch = top;
  top = std::max(0, top - heat_steps);
  const double target = 1.0 / double(heat::WantedFps(game_fps));
  int wanted = notch;
  heat_was = heat_steps;
  if (!dynres || notch > top) {
    wanted = top;
  } else if (avg > target * 1.12) {
    if (notch > 0) wanted = notch - 1;
    calm = 0;
    need_calm = 10;
  } else if (avg < target * 1.03) {
    if (++calm >= need_calm && notch < top) {
      wanted = notch + 1;
      calm = 0;
    }
  } else {
    calm = 0;
  }
  if (wanted != notch) {
    notch = wanted;
    const int scale_full = max_h > 720 ? 1440 : 720;  // the resolution scale's own height (0 = draw at that)
    const int h = kSteps[notch] >= scale_full ? 0 : kSteps[notch];
    rex::cvar::SetFlagByName("gpu_native_truth_draw_height", std::to_string(h));
    REXLOG_INFO("[wwe2k17][dynres] frame {}: {:.1f} ms vs {:.1f} ms wanted -> draw height {}p", n, avg * 1000.0,
                target * 1000.0, kSteps[notch]);
  }
}

inline void VdSwapOverride(mapped_void buffer_ptr, mapped_void fetch_ptr, mapped_void unk2, mapped_void unk3,
                           mapped_void unk4, mapped_u32 frontbuffer_ptr, mapped_u32 texture_format_ptr,
                           mapped_u32 color_space_ptr, mapped_u32 width, mapped_u32 height) {
  const uint64_t n = g_frames.fetch_add(1, std::memory_order_relaxed) + 1;
  wwe2k14::g_guest_frame.store(n, std::memory_order_relaxed);  // the ported layer counts guest frames from this
  if (n == 1 || n % 1800 == 0) REXLOG_INFO("[wwe2k17] guest frame {} (VdSwap hook alive)", n);
  if (REXCVAR_GET(wwe2k17_dt_patch)) wwe2k17::FollowFrameTime(n);
  if (n % 300 == 0) wwe2k17::threadstats::Report(n, 300);  // (0.3.14: every 300 frames, with the [why] line)
  // a short [native][seg] diagnostic (why textures are not filled by copy) a few times in a play session
  if (n == 7200 || n == 10800 || n == 14400) rex::cvar::SetFlagByName("gpu_native_segment_log", "4");
  uint32_t game_fps = 60;
  if (!g_dt_failed) {  // the game's frame-rate block: +8 = 60 in matches/menus, 30 in entrances and cutscenes
    game_fps = rex::memory::load_and_swap<uint32_t>(REX_KERNEL_MEMORY()->TranslateVirtual<const uint8_t*>(0x837C4710u) + 8);
    if (game_fps != 30) game_fps = 60;
    if (game_fps == 30 && REXCVAR_GET(wwe2k17_entrance_60)) {  // the game reads this block for its frame pacing: 60 there too
      rex::memory::store_and_swap<uint32_t>(
          REX_KERNEL_MEMORY()->TranslateVirtual<uint8_t*>(0x837C4710u) + 8, 60u);
      game_fps = 60;
    }
  }
  static double waited = 0;  // seconds the limiter held the last frame back
  wwe2k17::DynResTick(n, game_fps);
#if defined(__ANDROID__)
  {  // present_display_timing paces to the game's rate (SDK present_target_fps, 0 = 60): 60, or 30 in entrances. The
     // ported android_pace.h feeds it from frame_stats.h, which nothing calls in this port, so it is fed here.
    static const bool timing = rex::cvar::GetFlagByName("present_display_timing") == "true";
    static uint32_t published = 0;
    const uint32_t wanted = wwe2k17::heat::WantedFps(game_fps);
    if (timing && wanted != published) {
      published = wanted;
      rex::cvar::SetFlagByName("present_target_fps", std::to_string(wanted));
    }
  }
  {  // the phone's performance hint (android_perf_hint.h): tell the CPU governor the frame deadline
    static auto last = std::chrono::steady_clock::now();
    const auto now = std::chrono::steady_clock::now();
    const uint32_t wanted = wwe2k17::heat::WantedFps(game_fps);
    wwe2k17::perf_hint::g_target_fps.store(int(wanted), std::memory_order_relaxed);
    // At 30 a frame's own work counts, with a tenth to spare, not the time it was held back: else the clocks stay up for nothing.
    double ms = std::chrono::duration<double, std::milli>(now - last).count();
    if (wanted == 30) ms = std::max(1.0, (ms - waited * 1000.0) * 1.1);
    if (n > 60) wwe2k17::perf_hint::g_perf_hint.OnFrame(ms);
    last = now;
  }
  wwe2k17::heat::Tick();
#endif
  waited = wwe2k17::perf::LimitFrame(game_fps);
  rex::kernel::xboxkrnl::VdSwap_entry(buffer_ptr, fetch_ptr, unk2, unk3, unk4, frontbuffer_ptr, texture_format_ptr,
                                      color_space_ptr, width, height);
  // TRUE NATIVE (ported from the WWE 2K14 port): the swap's words VdSwap_entry just formed, queued for the no-ring consumer (no-op unless attached)
  wwe2k14::d3d_noring::AfterVdSwap(REX_KERNEL_MEMORY()->TranslateVirtual<uint8_t*>(0), buffer_ptr.guest_address());
}

}  // namespace wwe2k17

REX_HOOK(__imp__VdSwap, wwe2k17::VdSwapOverride)

#if defined(__ANDROID__)
#include <dlfcn.h>
#include <jni.h>
extern "C" JNIEXPORT jlong JNICALL Java_io_github_xav12k_wwe2k17_GameActivity_nativeFrameCount(JNIEnv*, jclass) {
  static bool logged = false;
  if (!logged) { logged = true; REXLOG_INFO("[wwe2k17] FPS overlay is reading the frame counter"); }
  return static_cast<jlong>(wwe2k17::g_frames.load(std::memory_order_relaxed));
}
// The pictures that frame generation has made and shown so far (the SDK's vulkan_framegen.cpp).
extern "C" JNIEXPORT jlong JNICALL Java_io_github_xav12k_wwe2k17_GameActivity_nativeMadeCount(JNIEnv*, jclass) {
  static const auto made = [] {
    void* const lib = dlopen("librexruntime.so", RTLD_NOW);
    return lib ? reinterpret_cast<uint64_t (*)()>(dlsym(lib, "rex_framegen_made")) : nullptr;
  }();
  return made ? static_cast<jlong>(made()) : 0;
}
// Why there are none at the moment.
extern "C" JNIEXPORT jstring JNICALL Java_io_github_xav12k_wwe2k17_GameActivity_nativeFramegenWhy(JNIEnv* env, jclass) {
  static const auto why = [] {
    void* const lib = dlopen("librexruntime.so", RTLD_NOW);
    return lib ? reinterpret_cast<void (*)(char*, size_t)>(dlsym(lib, "rex_framegen_why")) : nullptr;
  }();
  char text[200] = "";
  if (why) why(text, sizeof(text));
  for (char& c : text) if (c & 0x80) c = '?';  // (NewStringUTF wants its own kind of UTF-8)
  return env->NewStringUTF(text);
}
#endif

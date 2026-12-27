// wwe2k17 - less heat on phones (from the GALVAN port).
//   * WantedFps(): the rate the game really runs at. With "30 FPS" or frame generation to 60 that is 30, and the phone's governor is told
//     so (android_perf_hint.h): told 60, it kept the processor's clock up for frames that were waited for anyway.
//   * Steps(): once a second the phone's own forecast of its heat (AThermal, Android 11+). Close to the point where it would take the
//     clocks down, the draw height goes one step lower, then a second one; back up when it is cool again.
#pragma once

#include <rex/cvar.h>
#include <rex/logging.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>

#if defined(__ANDROID__)
#include <dlfcn.h>
#endif

REXCVAR_DECLARE(int32_t, wwe2k17_fps_limit);  // android_perf.h
REXCVAR_DEFINE_BOOL(wwe2k17_heat_guard, true, "wwe2k17",
                    "Android: lower the draw height by a step or two while the phone is close to throttling");

namespace wwe2k17::heat {

// Frame generation from 60 to 120: a phone that does not keep up 60 runs at an even 30 shown at 60 for a while instead.
inline bool Twice60() {
  static const bool on = rex::cvar::GetFlagByName("framegen") == "true" && rex::cvar::GetFlagByName("framegen_fps") == "60";
  return on;
}
inline std::atomic<bool> g_half{false};
// About twice a second (LimitFrame), in the game's 60 FPS mode: do the frames' own work times fit into 60?
inline void Sixty(bool fits) {
  using clock = std::chrono::steady_clock;
  static clock::time_point until;
  static int low = 0, hold = 30;
  const auto now = clock::now();
  if (!g_half.load(std::memory_order_relaxed)) {
    low = fits ? 0 : low + 1;
    if (low < 6) return;
    low = 0;
    until = now + std::chrono::seconds(hold);
    REXLOG_INFO("[fg] the game does not keep up 60: 30 shown at 60 for {} s at least", hold);
    hold = std::min(hold * 2, 300);
    g_half.store(true, std::memory_order_relaxed);
  } else if (fits && now >= until) {
    REXLOG_INFO("[fg] 60 shown at 120 again");
    g_half.store(false, std::memory_order_relaxed);
  }
}

// 30 or 60. game_fps: the game's own mode (30 in entrances and cutscenes).
inline uint32_t WantedFps(uint32_t game_fps) {
  static const bool thirty = !Twice60() && (rex::cvar::GetFlagByName("framegen") == "true" || REXCVAR_GET(wwe2k17_fps_limit) == 30);
  return thirty || g_half.load(std::memory_order_relaxed) || game_fps == 30 ? 30 : 60;
}

inline std::atomic<int> g_steps{0};
// How many steps the draw height has to be below the chosen one now (0 to 2).
inline int Steps() { return g_steps.load(std::memory_order_relaxed); }

// Once per guest frame.
inline void Tick() {
#if defined(__ANDROID__)
  using clock = std::chrono::steady_clock;
  using HeadroomFn = float (*)(void*, int);
  static HeadroomFn headroom = nullptr;
  static int (*status)(void*) = nullptr;
  static void* manager = nullptr;
  static clock::time_point next = clock::now() + std::chrono::seconds(20), told = next;  // (not while it starts)
  static int hot = 0, cool = 0;
  static bool off = !REXCVAR_GET(wwe2k17_heat_guard);
  if (off) return;
  const auto now = clock::now();
  if (now < next) return;
  next = now + std::chrono::seconds(1);  // (the system allows one question a second)
  if (!headroom) {
    void* lib = dlopen("libandroid.so", RTLD_NOW);
    auto acquire = lib ? reinterpret_cast<void* (*)()>(dlsym(lib, "AThermal_acquireManager")) : nullptr;
    headroom = lib ? reinterpret_cast<HeadroomFn>(dlsym(lib, "AThermal_getThermalHeadroom")) : nullptr;
    status = lib ? reinterpret_cast<int (*)(void*)>(dlsym(lib, "AThermal_getCurrentThermalStatus")) : nullptr;
    if (acquire && headroom) manager = acquire();
    if (!manager) {
      off = true;
      REXLOG_INFO("[heat] this Android does not tell (11 or newer does)");
      return;
    }
  }
  float h = headroom(manager, 10);  // in 10 seconds: 1.0 = the point where the clocks go down
  if (std::isnan(h) || h <= 0.0f) {
    // Some phones have no forecast (a Poco F5, all the time): then what Android says now. 2 is "moderate", 3 the clocks going down.
    const int now_hot = status ? status(manager) : -1;
    if (now_hot < 0) return;
    h = now_hot >= 3 ? 1.0f : now_hot == 2 ? 0.95f : 0.5f;
  }
  hot = h > 0.92f ? hot + 1 : 0;
  cool = h < 0.80f ? cool + 1 : 0;
  int steps = Steps();
  const int before = steps;
  if (hot >= 5 && steps < 2) {
    ++steps;
    hot = -20;  // (time to see whether it was enough)
  } else if (cool >= 30 && steps > 0) {
    --steps;
    cool = 0;
  }
  if (steps != before) {
    g_steps.store(steps, std::memory_order_relaxed);
    REXLOG_INFO("[heat] forecast {:.2f} (1 = throttling): {} step(s) below the chosen resolution now", h, steps);
  } else if (now - told > std::chrono::seconds(30)) {
    told = now;
    REXLOG_INFO("[heat] forecast {:.2f} (1 = throttling), {} step(s) down", h, steps);
  }
#endif
}

}  // namespace wwe2k17::heat

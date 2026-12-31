// wwe2k17 - GPU wait rest (heat fix). Idea from WWE2K17iOS by ibuhs (github.com/ibuhs/WWE2K17iOS, its game_fixes.cpp),
// written again here for this port; no code copied.
//
// Original-xex address (generated-backup, default.xex as on the disc). The game's Direct3D library waits for the GPU
// (ring space, fences, frame pacing) in loops that call sub_82B80C30 again and again: r3 = a wait record (+0 device,
// +8 the position seen last, +12 when it last moved). On the console it first pauses with db16cyc instructions; that
// pause becomes an empty ctr loop here, so the calling thread spins a whole core while the GPU thread works. It returns
// r3 = 1 for "keep waiting" and 0 when done or in the no-GPU mode.
//
// While it says "keep waiting": during the first millisecond with no progress the thread only yields (a short wait still
// ends as soon as the GPU catches up), after that the core rests in ARM's "wait for event" until the next event (the
// kernel's timer event stream wakes it at least every 0.1 ms). 0.3.12 slept there instead: a sleeping thread looks idle to
// the phone, which then lowers the clocks (0.3.12 log: the fastest core at 787 MHz on a cool phone). "Wait for event"
// counts as running, so the clocks stay up, at a fraction of a spin's power (the WWE 2K23 port's lesson). New progress
// (record +8 changes), another record, or a gap between calls starts the count again. --wwe2k17_gpu_wait_rest=false
// turns it off.
#pragma once

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/ppc/context.h>
#include <rex/ppc/func.h>

#include <sched.h>
#include <time.h>

#include <chrono>
#include <cstdint>
#include <cstring>

REXCVAR_DEFINE_BOOL(wwe2k17_gpu_wait_rest, true, "wwe2k17",
                    "A thread waiting for the GPU rests instead of spinning a whole core (less heat)");

namespace wwe2k17::gpu_wait_rest {
inline uint32_t GuestWord(const uint8_t* base, uint32_t address) {
  uint32_t v;
  std::memcpy(&v, base + address, sizeof(v));
  return __builtin_bswap32(v);
}
}  // namespace wwe2k17::gpu_wait_rest

REX_EXTERN(__imp__sub_82B80C30);
REX_HOOK_RAW(sub_82B80C30) {
  using Clock = std::chrono::steady_clock;
  thread_local uint32_t last_record = 0;
  thread_local uint32_t last_position = 0;
  thread_local Clock::time_point quiet_since{};
  thread_local Clock::time_point last_call{};

  const uint32_t record = ctx.r3.u32;
  __imp__sub_82B80C30(ctx, base);
  if (ctx.r3.u32 == 0 || record == 0 || !REXCVAR_GET(wwe2k17_gpu_wait_rest)) {
    return;
  }
  const uint32_t position = wwe2k17::gpu_wait_rest::GuestWord(base, record + 8);
  const auto now = Clock::now();
  if (record != last_record || position != last_position || now - last_call > std::chrono::milliseconds(2)) {
    last_record = record;
    last_position = position;
    quiet_since = now;
  }
  last_call = now;
  if (now - quiet_since < std::chrono::milliseconds(1)) {
    sched_yield();
  } else {
#if defined(__aarch64__)
    __asm__ __volatile__("wfe" ::: "memory");
#else
    const timespec rest = {0, 100000};  // 0.1 ms
    nanosleep(&rest, nullptr);
#endif
    last_call = Clock::now();
  }
}

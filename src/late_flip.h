// wwe2k17 - late flip (from the WWE 2K15 Android port's framerate_hook.cpp, which took it from the WWE 2K16 Android
// port's LATE_FLIP; same D3D-library function as WWE 2K14's sub_82CAA838 and WWE 2K15's sub_82BA4F98).
//
// (Original-xex builds: the workflow swaps in sub_82B7E9C0 and the rate word 0x837941D8.)
// sub_82BAE9A8 (D3D library, 4 instructions: lwz / rlwimi r11,r4,23,2,8 / stw / blr) stores the late-frame threshold:
// r3 = the device, the low 7 bits of r4 = a percentage of a refresh, kept in bits 23-29 of device+12284 (the field
// TRUE NATIVE's d3d_noring.h reads back as kDevLateThreshold). A frame that finishes later than that share of a refresh
// waits for the next one, so at 60 FPS a slightly late frame becomes a 33 ms hitch. With --wwe2k17_late_flip (default
// on) the threshold is 100 while the game runs at 60 (its rate word, 0x837C4718 = frame block 0x837C4710 + 8), so a late
// frame is shown at once. At 30 the game's own value stays, as in the 2K15 / 2K16 ports (forcing it then gave uneven
// 38-44 FPS there).
#pragma once

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/memory/utils.h>
#include <rex/ppc/context.h>
#include <rex/ppc/func.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

#include <cstdint>

REXCVAR_DEFINE_BOOL(wwe2k17_late_flip, true, "wwe2k17",
                    "At 60 FPS a late frame is shown at once instead of waiting a whole refresh (fewer hitches)");

namespace wwe2k17::late_flip {
inline constexpr uint32_t kRateWord = 0x837C4718u;  // the game's frame rate (60, or 30 in entrances / cutscenes)
inline uint32_t GameRate() {
  return rex::memory::load_and_swap<uint32_t>(REX_KERNEL_MEMORY()->TranslateVirtual<const uint8_t*>(kRateWord));
}
}  // namespace wwe2k17::late_flip

REX_EXTERN(__imp__sub_82BAE9A8);
REX_HOOK_RAW(sub_82BAE9A8) {
  if (REXCVAR_GET(wwe2k17_late_flip) && wwe2k17::late_flip::GameRate() == 60) {
    ctx.r4.u32 = (ctx.r4.u32 & ~0x7Fu) | 100u;
  }
  __imp__sub_82BAE9A8(ctx, base);
}

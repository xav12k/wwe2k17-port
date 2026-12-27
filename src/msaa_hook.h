// wwe2k17 - optional: build the 3D scene's render targets without MSAA (1 tile, 1x) instead of the game's 4x MSAA in
// 2 to 4 predicated-tiling strips. The GPU side then has far less to do and can use its fast path.
//   --wwe2k17_force_no_msaa=true
// Adapted from an earlier port's src/tiling_hooks.h (BSD 3-Clause); the engine code is
// the same shape in 2K17: sub_82AD9788 looks the layout up in a table, the caller (0x82B0A0C8) then creates the colour
// and depth targets from it. Hooks: config/msaa_hooks.toml.
#pragma once

#include <rex/cvar.h>
#include <rex/logging.h>
#include <rex/memory/utils.h>
#include <rex/ppc/context.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

#include <cstdint>

REXCVAR_DEFINE_BOOL(wwe2k17_force_no_msaa, false, "wwe2k17",
                    "Build the 3D scene without MSAA (1 tile, 1x): much less GPU work, no anti-aliasing");

namespace wwe2k17::msaa {

inline constexpr uint32_t kLayoutWidth = 12, kLayoutHeight = 16, kLayoutType = 20, kLayoutTiles = 24, kLayoutTile0 = 28;
inline constexpr uint32_t kCustomWidth = 296, kCustomHeight = 300;
inline constexpr uint64_t kEdramTiles = 2048;  // 10 MiB / 5120-byte tiles

inline uint32_t Load(uint32_t address) {
  return rex::memory::load_and_swap<uint32_t>(REX_KERNEL_MEMORY()->TranslateVirtual<const uint8_t*>(address));
}
inline void Store(uint32_t address, uint32_t value) {
  rex::memory::store_and_swap<uint32_t>(REX_KERNEL_MEMORY()->TranslateVirtual<uint8_t*>(address), value);
}

inline thread_local uint32_t t_forced_object = 0;  // the scene object whose layout was rewritten in this build
inline uint32_t g_logged = 0;

}  // namespace wwe2k17::msaa

// Mid-asm hooks (config/msaa_hooks.toml). Global, non-inline: the generated code declares them extern, so this header
// must be included in exactly one translation unit (main.cpp, through wwe2k17_app.h).

// 0x82B0A0CC: the layout at scene object + 12 is final (table, fallback or custom).
void wwe2k17_msaa_layout_chosen(PPCRegister& r31) {
  using namespace wwe2k17::msaa;
  const uint32_t object = r31.u32;
  t_forced_object = 0;
  if (!REXCVAR_GET(wwe2k17_force_no_msaa)) return;
  const uint32_t width = Load(object + kLayoutWidth), height = Load(object + kLayoutHeight);
  const uint32_t type = Load(object + kLayoutType), tiles = Load(object + kLayoutTiles);
  if (type == 0 || int32_t(width) <= 0 || int32_t(height) <= 0) return;  // already 1x, or nothing sensible
  const uint64_t per_target = (uint64_t(width) + 79) / 80 * ((uint64_t(height) + 15) / 16);
  if (2 * per_target > kEdramTiles) {
    if (g_logged++ < 8) REXLOG_INFO("[wwe2k17][msaa] {}x{} 1x colour + depth would not fit the EDRAM: left as it is", width, height);
    return;
  }
  // The engine's own 1-tile layout (what the lookup writes when no table entry matches), with type 0.
  Store(object + kLayoutType, 0);
  Store(object + kLayoutTiles, 1);
  Store(object + kLayoutTile0 + 0, 0);
  Store(object + kLayoutTile0 + 4, 0);
  Store(object + kLayoutTile0 + 8, width);
  Store(object + kLayoutTile0 + 12, height);
  t_forced_object = object;
  if (g_logged++ < 8)
    REXLOG_INFO("[wwe2k17][msaa] scene object 0x{:08X}: {}x{} was type {} with {} tile(s); built as 1x, 1 tile", object, width,
                height, type, tiles);
}

// 0x82B0A0E4: r11 = layout MSAA type; zero skips creating the scene targets.
void wwe2k17_msaa_create_gate(PPCRegister& r11, PPCRegister& r31) {
  using namespace wwe2k17::msaa;
  if (t_forced_object == r31.u32 && r11.u32 == 0) r11.u64 = 1;
}

// wwe2k17 - mods folder (from the WWE 2K15 Android port's wwe2k15_app.h MountMods; SDK patch 99z adds the overlay).
//
// Files in --wwe2k17_mods_dir (the launcher passes Download/WWE2K17/mods and makes it with a README) replace the
// game's files at the same relative path (for example mods\pac\menu\menu.pac), for a game folder or a disc image
// (both mounted at \Device\Harddisk0\Partition1) and for the title update's \UPDATE. Read-only: the game itself is
// never changed. An empty folder (or only the README) mounts nothing. --wwe2k17_mods=false turns it off.
#pragma once

#include <filesystem>
#include <memory>
#include <string>
#include <system_error>

#include <rex/cvar.h>
#include <rex/filesystem.h>
#include <rex/filesystem/devices/host_path_device.h>
#include <rex/logging.h>
#include <rex/string.h>
#include <rex/system/kernel_state.h>

REXCVAR_DEFINE_BOOL(wwe2k17_mods, true, "wwe2k17", "Files in the mods folder replace the game's files at the same path");
REXCVAR_DEFINE_STRING(wwe2k17_mods_dir, "", "wwe2k17", "The mods folder (the launcher passes Download/WWE2K17/mods)");

namespace wwe2k17::mods {
inline void Mount() {
  static bool mounted = false;
  if (mounted || !REXCVAR_GET(wwe2k17_mods)) return;
  const std::string dir = REXCVAR_GET(wwe2k17_mods_dir);
  if (dir.empty()) return;
  const std::filesystem::path mods(dir);
  std::error_code ec;
  size_t files = 0;
  for (const auto& e : std::filesystem::recursive_directory_iterator(mods, ec))
    if (e.is_regular_file(ec) && e.path().filename() != "README.txt") ++files;
  if (!files) return;
  auto* kernel = REX_KERNEL_STATE();
  auto* fs = kernel ? kernel->file_system() : nullptr;
  if (!fs) return;
  auto device = std::make_unique<rex::filesystem::HostPathDevice>("\\MODS", mods, true);
  if (!device->Initialize() || !fs->RegisterDevice(std::move(device))) {
    REXLOG_WARN("[wwe2k17][mods] could not mount the mods folder {}", rex::path_to_utf8(mods));
    return;
  }
  mounted = true;
  fs->RegisterOverlay("\\Device\\Harddisk0\\Partition1", "\\MODS");
  fs->RegisterOverlay("\\UPDATE", "\\MODS");
  REXLOG_INFO("[wwe2k17][mods] {} file(s) from {} replace the game's", files, rex::path_to_utf8(mods));
}
}  // namespace wwe2k17::mods

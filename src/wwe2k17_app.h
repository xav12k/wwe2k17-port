// wwe2k17 - ReXGlue Recompiled Project
//
// Customize your app by overriding virtual hooks from rex::ReXApp.

#pragma once

#include <rex/rex_app.h>
#include <rex/system/gpu_plugin.h>

#include "android_touch.h"  // the touch controls' virtual pad (TouchOverlay.java)
#include "dlc_install.h"  // DLC / title update packages from the launcher
#include "crash_trace.h"   // where a null-pointer crash happened
#include "frame_counter.h"  // frame count for the FPS overlay (FpsOverlay.java)
#include "missing_function_scan.h"
#include "code_gap_dump.h"
#include "android_gpu_profile.h"
#include "android_perf.h"
#include "msaa_hook.h"
#include "late_flip.h"
#include "mods_folder.h"  // Download/WWE2K17/mods replaces game files (needs SDK patch 99z)  // at 60 FPS a late frame is shown at once (the D3D late-frame threshold setter)
#if defined(__ANDROID__)
#include "android_driver.h"
#endif

class Wwe2k17App : public rex::ReXApp {
 public:
  using rex::ReXApp::ReXApp;

  static std::unique_ptr<rex::ui::WindowedApp> Create(
      rex::ui::WindowedAppContext& ctx) {
    return std::unique_ptr<Wwe2k17App>(new Wwe2k17App(ctx, "wwe2k17",
        PPCImageConfig));
  }

  // The game's code is loaded and its functions registered; its first thread has not started. Logs every spot in the
  // game's data that points into code no function covers (these end the game with "Call to invalid or unregistered
  // function" one at a time otherwise). The lines go to the log as "[wwe2k17][scan] ...".
  void OnPreLaunchModule() override {
    wwe2k17::ScanForUnregisteredFunctionPointers(runtime(), PPCImageConfig, 5000);
    wwe2k17::DumpCodeGaps(runtime());
    wwe2k17::DumpImage(runtime(), PPCImageConfig.image_base, PPCImageConfig.image_size);
    wwe2k17::dlc::Sync(user_data_root());
    wwe2k17::dlc::MountCache(user_data_root());
    wwe2k17::dlc::ApplyTitleUpdateVersion();
    wwe2k17::mods::Mount();  // after the game drive, the title update and the cache are mounted
  }

  // Load the Xenos GPU plugin (Vulkan). Without this the log says "no GPU emulation loaded (gpu_plugin not set)"
  // and the game has no graphics. Same approach as an earlier port.
  void OnPreSetup(rex::RuntimeConfig& config) override {
#if defined(__ANDROID__)
    wwe2k17::perf::PlaceOnBigCores();
    wwe2k17::perf::StartThreadPlacer();
    wwe2k17::android_driver::Install();  // custom Vulkan driver (Turnip) when the launcher chose one
#endif
    if (config.gpu_plugin.empty()) config.gpu_plugin = "xenos";
    if (!config.graphics) {
      config.graphics = rex::system::LoadGpuPlugin(config.gpu_plugin, "vulkan");
      if (!config.graphics) {
        REXLOG_WARN("[wwe2k17] GPU backend 'vulkan' unavailable in plugin '{}'; falling back to 'any'",
                    config.gpu_plugin);
        config.graphics = rex::system::LoadGpuPlugin(config.gpu_plugin, "any");
      }
    }
#if defined(__ANDROID__)
    // After the plugin is loaded: the GPU settings (gpu_native ...) are registered by the plugin's library.
    wwe2k17::gpu_profile::Apply();
    wwe2k14::d3d_owned::Apply();  // --wwe2k14_d3d_owned (TRUE NATIVE, off by default): the SDK settings it needs
    wwe2k14::blackbox::Open();  // logs/startup.txt + a crash report (what crashed, with a native backtrace)
    wwe2k14::blackbox::InstallCrashRecorder();
#endif
  }

  // After the SDK has set up (its own fault handler is in place): put ours in front of it.
  void OnPostSetup() override {
#if defined(__ANDROID__)
    wwe2k17::crash_trace::Install();
#endif
  }

  // Override virtual hooks for customization:
  // void OnPostInitLogging() override {}
  // void OnLoadXexImage(std::string& xex_image) override {}
  // void OnPostLoadXexImage() override {}
  // void OnCreateDialogs(rex::ui::ImGuiDrawer* drawer) override {}
  // std::unique_ptr<rex::ui::ImGuiDialog> CreateAchievementsOverlay() override;
  // std::unique_ptr<rex::ui::AchievementNotificationDialog>
  // CreateAchievementNotificationDialog() override;
  // void OnShutdown() override {}
  // void OnConfigurePaths(rex::PathConfig& paths) override {}
};

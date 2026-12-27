// wwe2k17 - Android custom Vulkan driver support (e.g. Turnip). Adapted from an earlier port's src/android_driver.h
// (BSD 3-Clause); uses libadrenotools (BSD-2-Clause) fetched at build time.
#pragma once
//
// The APK carries custom drivers built from source (tools\android\drivers: Turnip, Mesa's Adreno driver) next to the
// game's libraries, plus libadrenotools' hook libraries (thirdparty\libadrenotools, BSD-2-Clause). With
// --wwe2k17_android_driver=<soname> the SDK's Vulkan instance opens libvulkan through libadrenotools, which loads that
// driver in place of the phone's (SetVulkanLoaderOverride, SDK patch). Before handing it over, the driver is test-started
// here (an instance, at least one GPU): if that fails, the phone's own driver is used and the log says why.
//
// A driver that crashes the game cannot be caught here: the launcher writes a trial file before PLAY
// (--wwe2k17_android_driver_trial=<path>) and this deletes it after kTrialSeconds seconds. A trial file still there at the
// next launcher start means the driver did not get that far: the launcher goes back to the phone's driver and says so.
//
//   --wwe2k17_android_driver=libvulkan_freedreno.so   the driver's file name in the app's library folder
//   --wwe2k17_android_lib_dir=<nativeLibraryDir>/     GameActivity passes it (where the hooks and drivers are)
//   --wwe2k17_android_driver_dir=<dir>/               part 8: a driver the player imported (DriverImport.java), in
//                                                     the app's internal storage; the hooks stay in lib_dir
//   --wwe2k17_android_tmp_dir=<cache>/                Android 9 (API 28) needs a writable folder for patched libraries

#if defined(__ANDROID__)

#include <dlfcn.h>
#include <unistd.h>

#include <cstdint>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <thread>
#include <vector>

#include <adrenotools/driver.h>
#include <vulkan/vulkan.h>

#include <rex/cvar.h>
#include <rex/logging.h>

// From the SDK's rex/ui/vulkan/instance.h (that header pulls in RenderDoc's, which the
// Android SDK install does not carry.
namespace rex::ui::vulkan {
using VulkanLoaderOverride = void* (*)();
void SetVulkanLoaderOverride(VulkanLoaderOverride override_fn);
}  // namespace rex::ui::vulkan

REXCVAR_DEFINE_STRING(wwe2k17_android_driver, "", "wwe2k17",
                      "a bundled custom Vulkan driver's file name (e.g. libvulkan_freedreno.so); "
                      "empty = the phone's own driver (src/android_driver.h)");
REXCVAR_DEFINE_STRING(wwe2k17_android_lib_dir, "", "wwe2k17",
                      "the app's native library folder with a trailing / (GameActivity sets it)");
REXCVAR_DEFINE_STRING(wwe2k17_android_driver_dir, "", "wwe2k17",
                      "the folder (trailing /) of a driver the player imported in the "
                      "launcher; empty = the driver is in the library folder (bundled)");
REXCVAR_DEFINE_STRING(wwe2k17_android_tmp_dir, "", "wwe2k17",
                      "a writable folder with a trailing / for libadrenotools on Android 9");
REXCVAR_DEFINE_STRING(wwe2k17_android_driver_trial, "", "wwe2k17",
                      "the launcher's trial file for the chosen driver; deleted once the game has "
                      "drawn a few hundred frames with it");

namespace wwe2k17::android_driver {

inline constexpr int kTrialSeconds = 25;  // past the boot logos, with real draws behind it
inline std::string g_driver_used;              // empty = the phone's driver

// Instance + at least one GPU through this libvulkan handle; logs the GPU and driver it reports.
inline bool TestStart(void* handle, const std::string& name) {
  auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(handle, "vkGetInstanceProcAddr"));
  if (!gipa) {
    REXLOG_WARN("[driver] {}: no vkGetInstanceProcAddr", name);
    return false;
  }
  auto create = reinterpret_cast<PFN_vkCreateInstance>(gipa(nullptr, "vkCreateInstance"));
  if (!create) {
    REXLOG_WARN("[driver] {}: no vkCreateInstance", name);
    return false;
  }
  VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
  app.pApplicationName = "wwe2k17 driver test";
  app.apiVersion = VK_API_VERSION_1_1;
  VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
  ci.pApplicationInfo = &app;
  VkInstance instance = VK_NULL_HANDLE;
  VkResult r = create(&ci, nullptr, &instance);
  if (r != VK_SUCCESS || !instance) {
    REXLOG_WARN("[driver] {}: vkCreateInstance failed ({})", name, int(r));
    return false;
  }
  auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(gipa(instance, "vkDestroyInstance"));
  auto enumerate = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(gipa(instance, "vkEnumeratePhysicalDevices"));
  auto props = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(gipa(instance, "vkGetPhysicalDeviceProperties"));
  uint32_t count = 0;
  bool ok = enumerate && props && enumerate(instance, &count, nullptr) == VK_SUCCESS && count > 0;
  if (ok) {
    std::vector<VkPhysicalDevice> devices(count);
    enumerate(instance, &count, devices.data());
    VkPhysicalDeviceProperties p{};
    props(devices[0], &p);
    REXLOG_INFO("[driver] {}: {} GPU(s); first: {}, Vulkan {}.{}.{}, driver 0x{:08X}", name, count, p.deviceName,
                VK_API_VERSION_MAJOR(p.apiVersion), VK_API_VERSION_MINOR(p.apiVersion),
                VK_API_VERSION_PATCH(p.apiVersion), p.driverVersion);
  } else {
    REXLOG_WARN("[driver] {}: the driver reports no GPU", name);
  }
  if (destroy) destroy(instance, nullptr);
  return ok;
}

// The trial file goes once the game has run kTrialSeconds with the driver (a crash earlier leaves it behind).
inline void StartTrialTimer() {
  const std::string trial = REXCVAR_GET(wwe2k17_android_driver_trial);
  if (trial.empty() || g_driver_used.empty()) return;
  std::thread([trial]() {
    std::this_thread::sleep_for(std::chrono::seconds(kTrialSeconds));
    if (unlink(trial.c_str()) == 0)
      REXLOG_INFO("[driver] {} s without a crash with {}: trial file removed", kTrialSeconds, g_driver_used);
  }).detach();
}

// Turnip's ways of drawing (TU_DEBUG), as in the GALVAN port. Turnip builds for newer chips stopped on an Adreno 725 during play
// ("device lost"), here with frame generation after 22 s. Usually it sorts the triangles into tiles in the chip's own small memory;
// "sysmem" draws straight to the phone's memory, each further way leaves out one more thing. After each stop the next start is one way
// more careful (way.txt in the driver's folder). Imported Gen8 drivers (made for Adreno 8xx) start with the last one on a 7xx.
inline constexpr const char* kWays[] = {"", "sysmem", "sysmem,nolrz", "sysmem,nolrz,noubwc"};
// The chip's name from the phone's own driver ("Adreno (TM) 725"), before a custom one is opened: Turnip reads TU_DEBUG only once.
inline std::string PhoneGpu() {
  std::string found = "chip unknown";
  void* const lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
  const auto gipa = lib ? reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(lib, "vkGetInstanceProcAddr")) : nullptr;
  const auto create = gipa ? reinterpret_cast<PFN_vkCreateInstance>(gipa(nullptr, "vkCreateInstance")) : nullptr;
  VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
  app.apiVersion = VK_API_VERSION_1_1;
  VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
  ci.pApplicationInfo = &app;
  VkInstance instance = VK_NULL_HANDLE;
  if (!create || create(&ci, nullptr, &instance) != VK_SUCCESS || !instance) return found;
  const auto enumerate = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(gipa(instance, "vkEnumeratePhysicalDevices"));
  const auto props = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(gipa(instance, "vkGetPhysicalDeviceProperties"));
  const auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(gipa(instance, "vkDestroyInstance"));
  uint32_t count = 1;
  VkPhysicalDevice device = VK_NULL_HANDLE;
  if (enumerate && props && enumerate(instance, &count, &device) >= 0 && count && device) {
    VkPhysicalDeviceProperties p{};
    props(device, &p);
    found = p.deviceName;
  }
  if (destroy) destroy(instance, nullptr);
  return found;
}
inline void ChooseWay(const std::string& driver_dir, const std::string& name) {
  // Only Turnip knows these ways. Any other driver (Mali, Qualcomm's own) just has its name noted, for the launcher's message.
  setenv("WWE2K17_DRIVER_NOTE", (driver_dir + "|-").c_str(), 1);
  if (name.find("freedreno") == std::string::npos && name.find("turnip") == std::string::npos &&
      driver_dir.find("turnip") == std::string::npos) return;
  if (std::getenv("TU_DEBUG")) return;
  const std::string gpu = PhoneGpu();
  const size_t digit = gpu.find_first_of("0123456789");
  int way = 0;
  if (digit != std::string::npos && gpu[digit] == '7') way = driver_dir.find("gen8") != std::string::npos ? 3 : 1;
  // The glitch of 0.3.9 on an Adreno 725: wrestlers drawn as long stripes. A vertex shader here has 256 constants (the bones), which
  // Turnip loads in an "early preamble"; on Adreno 7xx such a load that reaches past c255 can spoil the next draw's constants (Mesa,
  // commit c6032750, QCTDD11168486: worked around for the 740's family only, and newer versions make more of these preambles). So
  // none of them. (The SDK keeps the compiled shaders of this setting in a file of their own.)
  if (digit != std::string::npos && gpu[digit] == '7' && !std::getenv("IR3_SHADER_DEBUG")) setenv("IR3_SHADER_DEBUG", "noearlypreamble", 1);
  const std::string file = driver_dir + "way.txt";
  if (std::FILE* f = std::fopen(file.c_str(), "r")) {
    int n = 0;
    if (std::fscanf(f, "%d", &n) == 1 && n > way && n <= 3) way = n;
    std::fclose(f);
  }
  // The last run ended because this driver stopped?
  const char* const stopped = std::getenv("WWE2K17_STOPPED_FILE");
  if (std::FILE* f = stopped ? std::fopen(stopped, "r") : nullptr) {
    char note[600] = "";
    if (!std::fgets(note, sizeof(note), f)) note[0] = 0;
    std::fclose(f);
    if (std::string(note).rfind(driver_dir + "|", 0) == 0) {
      const int was = std::atoi(note + driver_dir.size() + 1);
      if (was >= way && way < 3) {
        way = was < 3 ? was + 1 : 3;
        if (std::FILE* w = std::fopen(file.c_str(), "w")) {
          std::fprintf(w, "%d\n", way);
          std::fclose(w);
        }
      }
      std::remove(stopped);
    }
  }
  if (*kWays[way]) setenv("TU_DEBUG", kWays[way], 1);
  setenv("WWE2K17_DRIVER_NOTE", (driver_dir + "|" + std::to_string(way)).c_str(), 1);
  REXLOG_INFO("[driver] {}: way of drawing {} ({}), shaders {}", gpu, way, *kWays[way] ? kWays[way] : "the driver's own choice",
              std::getenv("IR3_SHADER_DEBUG") ? std::getenv("IR3_SHADER_DEBUG") : "as usual");
}

// SetVulkanLoaderOverride callback: the custom driver's libvulkan, or nullptr (the phone's driver).
inline void* OpenDriver() {
  const std::string name = REXCVAR_GET(wwe2k17_android_driver);
  const std::string lib_dir = REXCVAR_GET(wwe2k17_android_lib_dir);
  if (name.empty()) return nullptr;
  if (lib_dir.empty()) {
    REXLOG_WARN("[driver] {} chosen but no library folder given: the phone's driver is used", name);
    return nullptr;
  }
  const std::string tmp = REXCVAR_GET(wwe2k17_android_tmp_dir);
  // Part 8: an imported driver sits in its own folder; libadrenotools' hooks always come from the library folder.
  std::string driver_dir = REXCVAR_GET(wwe2k17_android_driver_dir);
  if (driver_dir.empty()) driver_dir = lib_dir;
  else if (driver_dir.back() != '/') driver_dir += '/';  // libadrenotools joins folder + name as they are
  ChooseWay(driver_dir, name);
  REXLOG_INFO("[driver] opening {} from {}", name, driver_dir);
  void* handle = adrenotools_open_libvulkan(RTLD_NOW, ADRENOTOOLS_DRIVER_CUSTOM, tmp.empty() ? nullptr : tmp.c_str(),
                                            lib_dir.c_str(), driver_dir.c_str(), name.c_str(), nullptr, nullptr);
  if (!handle) {
    unsetenv("WWE2K17_DRIVER_NOTE");  // (the phone's own driver draws)
    REXLOG_WARN("[driver] libadrenotools could not open {} ({}): the phone's driver is used", name, dlerror() ? dlerror() : "");
    return nullptr;
  }
  if (!TestStart(handle, name)) {
    REXLOG_WARN("[driver] {} did not start: the phone's driver is used", name);
    return nullptr;  // the handle stays open: unloading a half-started driver is not safe
  }
  REXLOG_INFO("[driver] using {} (custom driver)", name);
  g_driver_used = name;
  StartTrialTimer();
  return handle;
}

// OnPreSetup, before anything starts Vulkan.
inline void Install() { rex::ui::vulkan::SetVulkanLoaderOverride(&OpenDriver); }

}  // namespace wwe2k17::android_driver

#endif  // __ANDROID__

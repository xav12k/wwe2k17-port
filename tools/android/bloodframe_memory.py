#!/usr/bin/env python3
"""Bloodframe, one change: shared memory for its output that the phone really gives out.

  bloodframe_memory.py <checkout of github.com/ducvd89/bloodframe>

The library writes the made picture straight into a hardware buffer when the Vulkan driver says it can, and needs a buffer with
GPU_DATA_BUFFER for that. Qualcomm's driver says so, but on a Poco F5 Android's memory service refuses that buffer (usage 0x1000300,
error 1), and frame generation never started. So the buffer is tried first; if it is refused, the library draws into a picture of its
own and copies it, as it already does with Turnip.
"""
import pathlib, sys

f = pathlib.Path(sys.argv[1]) / "framegen/src/core/device.cpp"
t = f.read_text()
if "outputBufferAllocates" not in t:
    def replace(old, new):
        global t
        if t.count(old) != 1:
            raise SystemExit(f"Patch mismatch: {old[:60]!r}")
        t = t.replace(old, new)
    replace('#include <algorithm>\n', '''#ifdef __ANDROID__
#include <android/hardware_buffer.h>
#endif
#include <algorithm>
''')
    replace('''    const bool storageOutput = probeAhbImageUsage(physicalDevice, sharedFormat,
        VK_IMAGE_USAGE_STORAGE_BIT);
''', '''    const auto outputBufferAllocates = [] {
        AHardwareBuffer_Desc desc{};
        desc.width = 1280;
        desc.height = 720;
        desc.layers = 1;
        desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT
            | AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER;
        AHardwareBuffer* buffer = nullptr;
        const bool ok = AHardwareBuffer_allocate(&desc, &buffer) == 0 && buffer != nullptr;
        if (buffer != nullptr)
            AHardwareBuffer_release(buffer);
        return ok;
    };
    const bool storageOutput = probeAhbImageUsage(physicalDevice, sharedFormat,
        VK_IMAGE_USAGE_STORAGE_BIT) && outputBufferAllocates();
''')
    f.write_text(t)
print("Bloodframe: the output's memory is tried first")

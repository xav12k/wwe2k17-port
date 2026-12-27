// The launcher intro (assets/intro.mp4) is linked into libmain.so itself (.incbin) and read back through JNI by
// IntroActivity, so it ships inside the native library instead of as a loose asset file.
#if defined(__ANDROID__)
#include <jni.h>
#include <cstdio>

#ifndef WWE2K17_INTRO_PATH
#error "WWE2K17_INTRO_PATH must be set by CMake"
#endif

__asm__(
    ".section .rodata\n"
    ".balign 16\n"
    ".global wwe2k17_intro_begin\n"
    "wwe2k17_intro_begin:\n"
    ".incbin \"" WWE2K17_INTRO_PATH "\"\n"
    ".global wwe2k17_intro_end\n"
    "wwe2k17_intro_end:\n"
    ".byte 0\n"
    ".text\n");
extern "C" const unsigned char wwe2k17_intro_begin[];
extern "C" const unsigned char wwe2k17_intro_end[];

// Writes the intro to `path`; returns its size in bytes (0 = failed).
extern "C" JNIEXPORT jlong JNICALL Java_io_github_xav12k_wwe2k17_IntroActivity_nativeExtractIntro(JNIEnv* env, jclass, jstring jpath) {
  const char* path = env->GetStringUTFChars(jpath, nullptr);
  if (!path) return 0;
  size_t n = static_cast<size_t>(wwe2k17_intro_end - wwe2k17_intro_begin);
  FILE* f = std::fopen(path, "wb");
  size_t w = f ? std::fwrite(wwe2k17_intro_begin, 1, n, f) : 0;
  if (f) std::fclose(f);
  env->ReleaseStringUTFChars(jpath, path);
  return w == n ? static_cast<jlong>(n) : 0;
}
#endif

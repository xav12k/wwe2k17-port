# wwe2k17 - ReXGlue Recompiled Project
#
# SDK boilerplate lives in generated/rexglue.cmake (PC / local builds) or cmake/rexglue_pregenerated.cmake (the
# Android build on GitHub Actions, see tools/android/).

cmake_minimum_required(VERSION 3.25)
project(wwe2k17 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# WWE2K17_PREGENERATED=ON: the recompiled C++ in generated/default/ was made earlier (on the phone) and is simply
# compiled. The normal glue also re-runs codegen, which needs the game's default.xex: a build machine without the
# game cannot do that, so this uses the same glue without the codegen step.
option(WWE2K17_PREGENERATED "Build from generated/default/ as it is (no codegen step)" OFF)
if(WWE2K17_PREGENERATED)
    include(cmake/rexglue_pregenerated.cmake)
else()
    include(generated/rexglue.cmake)
endif()

# Sources
set(WWE2K17_SOURCES
    src/main.cpp
)

if(ANDROID)
    # A shared library: SDL's Java activity loads libmain.so and calls SDL_main (the SDK's windowed_app_main_sdl.cpp,
    # added by rexglue_configure_target). Same arrangement as an earlier port.
    add_library(wwe2k17 SHARED ${WWE2K17_SOURCES} src/intro_blob.cpp)
    target_compile_definitions(wwe2k17 PRIVATE WWE2K17_INTRO_PATH="${CMAKE_CURRENT_SOURCE_DIR}/assets/intro.mp4")
    set_source_files_properties(src/intro_blob.cpp PROPERTIES OBJECT_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/assets/intro.mp4")
    set_target_properties(wwe2k17 PROPERTIES OUTPUT_NAME main)
elseif(WIN32)
    add_executable(wwe2k17 WIN32 ${WWE2K17_SOURCES})
else()
    add_executable(wwe2k17 ${WWE2K17_SOURCES})
endif()

rexglue_setup_target(wwe2k17 GPU_PLUGINS xenos)

if(ANDROID)
    target_link_libraries(wwe2k17 PRIVATE android log)
    # Custom Vulkan drivers (src/android_driver.h): libadrenotools (BSD-2-Clause) is fetched into thirdparty/ by the
    # build (git clone --recursive https://github.com/bylaws/libadrenotools); its hook libraries go into the APK.
    set(WWE2K17_ADRENOTOOLS "${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/libadrenotools")
    if(NOT EXISTS "${WWE2K17_ADRENOTOOLS}/CMakeLists.txt")
        message(FATAL_ERROR "thirdparty/libadrenotools is missing (git clone --recursive https://github.com/bylaws/libadrenotools thirdparty/libadrenotools)")
    endif()
    if(NOT CMAKE_ANDROID_ARCH_ABI)
        set(CMAKE_ANDROID_ARCH_ABI ${ANDROID_ABI})
    endif()
    add_subdirectory("${WWE2K17_ADRENOTOOLS}" adrenotools EXCLUDE_FROM_ALL)
    target_link_libraries(wwe2k17 PRIVATE adrenotools)
    add_dependencies(wwe2k17 hook_impl main_hook)
    # Report every error of a pass, not the first 20 (the build machine is remote: one run should show them all).
    foreach(_wwe2k17_t wwe2k17 wwe2k17_recomp)
        if(TARGET ${_wwe2k17_t})
            target_compile_options(${_wwe2k17_t} PRIVATE -ferror-limit=0)
        endif()
    endforeach()
    # The recompiled code is ~300 big files: -O2 compiles noticeably faster than Release's -O3 for little speed
    # difference on this kind of code (straight-line register arithmetic).
    if(TARGET wwe2k17_recomp)
        target_compile_options(wwe2k17_recomp PRIVATE -O2)
    endif()
endif()

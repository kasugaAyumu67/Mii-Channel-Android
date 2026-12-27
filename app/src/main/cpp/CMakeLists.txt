cmake_minimum_required(VERSION 3.22)
project(MiiChannelNative C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Repository root: app/src/main/cpp -> up four levels.
get_filename_component(WII_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)

# Folder with recompiled_game*.cpp generated on a PC from main.dol by wiirecomp
# (see docs/ANDROID.md). Empty means an APK without game code.
set(WII_GAME_DIR "" CACHE PATH "Folder with recompiled_game*.cpp generated from main.dol")

# Commit shown in the runtime log: the CI commit when available.
set(WII_BUILD_COMMIT "unknown")
if(DEFINED ENV{GITHUB_SHA} AND NOT "$ENV{GITHUB_SHA}" STREQUAL "")
    set(WII_BUILD_COMMIT "$ENV{GITHUB_SHA}")
endif()

# SDL2 is pinned and built as libSDL2.so, the library SDLActivity loads first.
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
include(FetchContent)
FetchContent_Declare(SDL2
    GIT_REPOSITORY https://github.com/libsdl-org/SDL.git
    GIT_TAG release-2.30.9
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(SDL2)

# libmain.so: the runtime (native_main_linux.cpp exports SDL_main on Android) plus the game code.
set(WII_RUNTIME_SOURCES "${WII_ROOT}/src/runtime/native_main_linux.cpp")
set(WII_GAME_SOURCES "")
if(WII_GAME_DIR)
    file(GLOB WII_GAME_SOURCES CONFIGURE_DEPENDS "${WII_GAME_DIR}/recompiled_game*.cpp")
    if(NOT WII_GAME_SOURCES)
        message(FATAL_ERROR "No recompiled_game*.cpp in WII_GAME_DIR='${WII_GAME_DIR}'. See docs/ANDROID.md.")
    endif()
    set(WII_MAIN_SOURCES ${WII_RUNTIME_SOURCES} ${WII_GAME_SOURCES})
else()
    set(WII_MAIN_SOURCES "${WII_ROOT}/src/runtime/android_no_game.cpp")
    message(STATUS "WII_GAME_DIR not set: building APK without game code")
endif()

add_library(main SHARED ${WII_MAIN_SOURCES})
set_target_properties(main PROPERTIES OUTPUT_NAME main)
target_include_directories(main PRIVATE "${WII_ROOT}/include")
if(WII_GAME_DIR)
    target_include_directories(main PRIVATE "${WII_GAME_DIR}")
endif()
target_compile_definitions(main PRIVATE
    WII_NO_OPENSSL                     # the NDK has no OpenSSL; only encrypted WBFS needs it
    WII_BUILD_COMMIT=${WII_BUILD_COMMIT})
target_compile_options(main PRIVATE -O2)
target_link_libraries(main PRIVATE SDL2 log android m dl)

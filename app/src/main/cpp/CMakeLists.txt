cmake_minimum_required(VERSION 3.22)
project(studio_whisper LANGUAGES C CXX)

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "")
set(GGML_NATIVE OFF CACHE BOOL "")
set(GGML_OPENMP OFF CACHE BOOL "")
set(GGML_CPU_ARM_ARCH "" CACHE STRING "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "")
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Keep CPU inference optimized even in a debug APK.
add_compile_options(-O3)
FetchContent_Declare(whisper_cpp
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.8.2
    URL_HASH SHA256=bcee25589bb8052d9e155369f6759a05729a2022d2a8085c1aa4345108523077
    TLS_VERIFY ON
)
FetchContent_MakeAvailable(whisper_cpp)

add_library(studio_whisper SHARED cpu_whisper.cpp)
target_compile_features(studio_whisper PRIVATE cxx_std_17)
target_link_libraries(studio_whisper PRIVATE whisper log)
target_link_options(studio_whisper PRIVATE "-Wl,--exclude-libs,ALL")

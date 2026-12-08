cmake_minimum_required(VERSION 3.22.1)
project(socialsim_llama LANGUAGES C CXX)

# Keep the APK debug-signed, but always compile native llama.cpp code optimized.
set(CMAKE_BUILD_TYPE Release CACHE STRING "Native CMake build type" FORCE)
include(FetchContent)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_CPU ON CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)

# Immutable upstream revision verified to include Qwen3, LFM2, LFM3,
# n_batch/n_ubatch configuration, and the CPU llama_decode abort callback.
FetchContent_Declare(
    llama_cpp_source
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG aa16847d7c49c1094d076dc8e1cdd2413b485a98
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp_source)

add_library(socialsim_llama SHARED native-lib.cpp)
target_compile_features(socialsim_llama PRIVATE cxx_std_17)
find_library(android-log-lib log)
target_link_libraries(socialsim_llama PRIVATE llama ${android-log-lib})

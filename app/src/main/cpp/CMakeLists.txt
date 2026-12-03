cmake_minimum_required(VERSION 3.22.1)

project(socialsim_llama LANGUAGES C CXX)

include(FetchContent)

# Keep the native build focused on Android CPU inference.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)

# Fetch the official llama.cpp source during the GitHub build.
FetchContent_Declare(
    llama_cpp_source
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG master
    GIT_SHALLOW TRUE
)

FetchContent_MakeAvailable(llama_cpp_source)

# JNI library loaded by System.loadLibrary("socialsim_llama").
add_library(
    socialsim_llama
    SHARED
    native-lib.cpp
)

target_compile_features(
    socialsim_llama
    PRIVATE
    cxx_std_17
)

find_library(
    android-log-lib
    log
)

target_link_libraries(
    socialsim_llama
    PRIVATE
    llama
    ${android-log-lib}
)

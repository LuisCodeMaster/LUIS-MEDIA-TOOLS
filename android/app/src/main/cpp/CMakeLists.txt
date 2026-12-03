cmake_minimum_required(VERSION 3.22.1)
project(luislegendas)

# whisper.cpp e baixado pelo CI (tag fixa) para esta pasta; ver .github/workflows/android.yml
set(WHISPER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# celulares fortes (ARMv8.2+): produto escalar e meia precisao aceleram muito o Whisper
message(STATUS "ABI: ${ANDROID_ABI}")
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()
add_subdirectory(${WHISPER_DIR} whisper-build)

add_library(luislegendas SHARED whisper_jni.cpp)
target_link_libraries(luislegendas whisper log android)

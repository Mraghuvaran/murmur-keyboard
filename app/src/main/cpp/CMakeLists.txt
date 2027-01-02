cmake_minimum_required(VERSION 3.22.1)
project(murmur_jni LANGUAGES C)

set(TINYASR_DIR "${CMAKE_CURRENT_LIST_DIR}/tinyasr")
set(TINYASR_LIB "${TINYASR_DIR}/${ANDROID_ABI}/libtinyasr.a")

if(NOT EXISTS "${TINYASR_LIB}")
    message(FATAL_ERROR
        "Missing prebuilt TinyASR archive ${TINYASR_LIB}. "
        "Rebuild it with scripts/build_native.ps1 and verify it against "
        "third_party/tinyasr/SHA256SUMS.")
endif()

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION "${TINYASR_LIB}")

add_library(murmur SHARED murmur_jni.c)
target_include_directories(murmur PRIVATE "${TINYASR_DIR}/include")
target_link_libraries(murmur tinyasr log android)

cmake_minimum_required(VERSION 3.22)
project(khatasnap LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
option(KHATASNAP_VOICE "Build TinyASR" ON)
option(KHATASNAP_SMART "Build the LFM3 parser" OFF)

if(KHATASNAP_SMART)
    include(smart.cmake)
endif()

if(NOT KHATASNAP_VOICE)
    return()
endif()

add_library(paisa_speech SHARED tiny_english.cpp)
target_link_options(paisa_speech PRIVATE "-Wl,-z,max-page-size=16384")

find_program(CARGO_EXECUTABLE NAMES cargo HINTS "$ENV{HOME}/.cargo/bin" REQUIRED)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(TINYASR_TARGET aarch64-linux-android)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(TINYASR_TARGET x86_64-linux-android)
endif()

set(TINYASR_SOURCE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/tinyasr")
set(TINYASR_BUILD "${CMAKE_CURRENT_BINARY_DIR}/tinyasr-target")
set(TINYASR_LIB "${TINYASR_BUILD}/${TINYASR_TARGET}/release/libtinyasr.a")
file(GLOB_RECURSE TINYASR_CODE CONFIGURE_DEPENDS "${TINYASR_SOURCE}/src/*.rs")
add_custom_command(
    OUTPUT "${TINYASR_LIB}"
    COMMAND "${CARGO_EXECUTABLE}" build --offline --locked --release --features c-api
        --manifest-path "${TINYASR_SOURCE}/Cargo.toml"
        --target "${TINYASR_TARGET}" --target-dir "${TINYASR_BUILD}"
    DEPENDS "${TINYASR_SOURCE}/Cargo.toml" "${TINYASR_SOURCE}/Cargo.lock" ${TINYASR_CODE}
    VERBATIM
)
add_custom_target(tinyasr_build DEPENDS "${TINYASR_LIB}")
add_dependencies(paisa_speech tinyasr_build)
target_include_directories(paisa_speech PRIVATE "${TINYASR_SOURCE}/include")
target_link_libraries(paisa_speech PRIVATE "${TINYASR_LIB}" log dl m)

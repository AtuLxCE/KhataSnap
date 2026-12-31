cmake_minimum_required(VERSION 3.22)
project(paisa_speech LANGUAGES C CXX)

include(FetchContent)
set(CMAKE_CXX_STANDARD 17)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(CMAKE_C_FLAGS_DEBUG "-O3 -g")
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -g")
FetchContent_Declare(whisper
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.8.3
    URL_HASH SHA256=870ba21409cdf66697dc4db15ebdb13bc67037d76c7cc63756c81471d8f1731a)
FetchContent_MakeAvailable(whisper)

add_library(paisa_speech SHARED speech.cpp)
target_link_libraries(paisa_speech PRIVATE whisper)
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
target_sources(paisa_speech PRIVATE tiny_english.cpp)
target_include_directories(paisa_speech PRIVATE "${TINYASR_SOURCE}/include")
target_link_libraries(paisa_speech PRIVATE "${TINYASR_LIB}" log dl m)

cmake_minimum_required(VERSION 3.22.1)
project(dhvanilame LANGUAGES C)

set(LAME_DIR "${CMAKE_CURRENT_SOURCE_DIR}/lame")

set(LAME_SOURCES
    "${LAME_DIR}/VbrTag.c"
    "${LAME_DIR}/bitstream.c"
    "${LAME_DIR}/encoder.c"
    "${LAME_DIR}/fft.c"
    "${LAME_DIR}/gain_analysis.c"
    "${LAME_DIR}/id3tag.c"
    "${LAME_DIR}/lame.c"
    "${LAME_DIR}/newmdct.c"
    "${LAME_DIR}/presets.c"
    "${LAME_DIR}/psymodel.c"
    "${LAME_DIR}/quantize.c"
    "${LAME_DIR}/quantize_pvt.c"
    "${LAME_DIR}/reservoir.c"
    "${LAME_DIR}/set_get.c"
    "${LAME_DIR}/tables.c"
    "${LAME_DIR}/takehiro.c"
    "${LAME_DIR}/util.c"
    "${LAME_DIR}/vbrquantize.c"
    "${LAME_DIR}/version.c"
)

add_library(dhvanilame SHARED
    "${CMAKE_CURRENT_SOURCE_DIR}/dhvani_lame_jni.c"
    ${LAME_SOURCES}
)

target_include_directories(dhvanilame PRIVATE
    "${LAME_DIR}"
)

target_compile_options(dhvanilame PRIVATE
    -O3
    -DHAVE_CONFIG_H
    -Wno-unused-parameter
    -Wno-sign-compare
    -Wno-deprecated-declarations
)

find_library(log-lib log)

target_link_libraries(dhvanilame PRIVATE
    ${log-lib}
    m
)

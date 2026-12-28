cmake_minimum_required(VERSION 3.22.1)
project(dj_engine VERSION 1.0.0)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(OBOE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/oboe")
set(ENGINE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/engine")
set(DR_LIBS "${CMAKE_CURRENT_SOURCE_DIR}/third_party/dr_libs")
set(STRETCH_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/signalsmith-stretch")
set(LINEAR_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/signalsmith-linear")
set(QM_DSP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/qm-dsp")
set(EBUR128_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/libebur128")

add_subdirectory("${OBOE_DIR}" oboe-build)
add_subdirectory("${QM_DSP_DIR}" qm-dsp-build)
add_subdirectory("${EBUR128_DIR}" ebur128-build)
include("${CMAKE_CURRENT_SOURCE_DIR}/third_party/opus_stack.cmake")

add_library(dj_engine SHARED
  "${ENGINE_DIR}/dj_engine.cpp"
  "${ENGINE_DIR}/last_error.cpp"
  "${ENGINE_DIR}/rt_alloc.cpp"
  dj_jni.cpp
)
if (WEDDINGCUE_RT_ALLOC)
  target_compile_definitions(dj_engine PRIVATE WEDDINGCUE_RT_ALLOC=1)
  target_link_options(dj_engine PRIVATE -Wl,--wrap=malloc -Wl,--wrap=calloc -Wl,--wrap=realloc)
endif()
target_compile_definitions(dj_engine PRIVATE _USE_MATH_DEFINES)
target_compile_options(dj_engine PRIVATE -fexceptions)

target_include_directories(dj_engine PRIVATE
  "${ENGINE_DIR}"
  "${DR_LIBS}"
  "${STRETCH_DIR}"
  "${LINEAR_DIR}/include"
  "${QM_DSP_DIR}"
  "${EBUR128_DIR}"
)

find_library(log-lib log)

target_link_libraries(dj_engine
  qm_dsp
  ebur128
  oboe
  opusfile
  vorbisfile
  android
  mediandk
  ${log-lib}
)

cmake_minimum_required(VERSION 3.22.1)
project(nexamusic_analysis LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(nexamusic_analysis SHARED
    audio_analysis.cpp
    tempo_analysis.cpp
    resampler.cpp
    mel_spectrogram.cpp
    vocal_spectrogram.cpp
    jni/analysis_jni.cpp
    jni/mel_jni.cpp
    jni/vocal_jni.cpp
)

target_include_directories(nexamusic_analysis PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    # jni/*.cpp include their siblings as "analyzer/foo.h" (this module's own
    # name as a prefix), while the root-level .cpp files include them bare —
    # the parent dir satisfies the former without breaking the latter.
    ${CMAKE_CURRENT_SOURCE_DIR}/..
)

# -ffast-math is deliberately NOT enabled: the analyzer's log/mel-adjacent
# arithmetic (see audio_analysis.cpp) is tuned against exact IEEE behaviour.
target_compile_options(nexamusic_analysis PRIVATE -O3 -fvisibility=hidden)

find_library(log-lib log)
target_link_libraries(nexamusic_analysis ${log-lib})

# Required for Android's 16 KB page size devices — without this the linker
# defaults to 4 KB ELF segment alignment and the loader refuses/degrades the
# library at runtime (surfaces as a silent System.loadLibrary failure, not a
# crash, since callers wrap it in runCatching).
target_link_options(nexamusic_analysis PRIVATE "-Wl,-z,max-page-size=16384")

# --- PAPYDJ Pro DJ (Oboe + Essentia + Rubber Band) optional adapter ---
# Builds only when the third-party headers/libs are present for the target ABI.
# This preserves the existing nexamusic_analysis target unchanged.
set(PAPYDJ_THIRD_PARTY "${CMAKE_CURRENT_SOURCE_DIR}/../third_party")
set(PAPYDJ_TP_INCLUDE "${PAPYDJ_THIRD_PARTY}")
set(PAPYDJ_TP_LIB "${PAPYDJ_THIRD_PARTY}")

set(_PAPYDJ_PRODJ_DEPS_OK TRUE)
foreach(dep oboe essentia rubberband)
    if(NOT EXISTS "${PAPYDJ_TP_INCLUDE}/${dep}/include")
        message(STATUS "papydj_pro_dj: missing ${dep} headers at ${PAPYDJ_TP_INCLUDE}/${dep}/include (skipping)")
        set(_PAPYDJ_PRODJ_DEPS_OK FALSE)
    endif()
    if(NOT EXISTS "${PAPYDJ_TP_LIB}/${dep}/lib/${ANDROID_ABI}")
        message(STATUS "papydj_pro_dj: missing ${dep} lib for ${ANDROID_ABI} (skipping)")
        set(_PAPYDJ_PRODJ_DEPS_OK FALSE)
    endif()
endforeach()

if(_PAPYDJ_PRODJ_DEPS_OK)
    add_library(papydj_pro_dj SHARED
        ../prodj/pro_dj_jni.cpp
        ../prodj/oboe_controller.cpp
        ../prodj/essentia_adapter.cpp
        ../prodj/rubberband_adapter.cpp
    )
    target_compile_features(papydj_pro_dj PRIVATE cxx_std_17)
    target_include_directories(papydj_pro_dj PRIVATE
        ../prodj
        "${PAPYDJ_TP_INCLUDE}/oboe/include"
        "${PAPYDJ_TP_INCLUDE}/essentia/include"
        "${PAPYDJ_TP_INCLUDE}/rubberband/include"
    )
    target_link_libraries(papydj_pro_dj PRIVATE
        "${PAPYDJ_TP_LIB}/oboe/lib/${ANDROID_ABI}/liboboe.a"
        "${PAPYDJ_TP_LIB}/essentia/lib/${ANDROID_ABI}/libessentia.a"
        "${PAPYDJ_TP_LIB}/rubberband/lib/${ANDROID_ABI}/librubberband.a"
        android log
    )
    target_compile_options(papydj_pro_dj PRIVATE -O2 -fvisibility=hidden)
    target_link_options(papydj_pro_dj PRIVATE "-Wl,-z,max-page-size=16384")
    message(STATUS "papydj_pro_dj: enabled for ${ANDROID_ABI}")
else()
    message(STATUS "papydj_pro_dj: disabled (third_party deps not present); existing nexamusic_analysis unchanged")
endif()

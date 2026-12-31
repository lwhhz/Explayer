# Manual cross-compile script for libessentia_rhythm.so (not wired into the Gradle build).
#
# Usage (from repo root, with an ASCII path workaround if the repo path has non-ASCII characters):
#   cmake -S androidApp/src/main/cpp/essentia-rhythm -B <build-dir> \
#     -G Ninja \
#     -DESSENTIA_SRC=<path-to-essentia-v2.1_beta5-source> \
#     -DCMAKE_TOOLCHAIN_FILE=<ndk>/build/cmake/android.toolchain.cmake \
#     -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static \
#     -DCMAKE_BUILD_TYPE=Release
#   cmake --build <build-dir> --target essentia_rhythm
cmake_minimum_required(VERSION 3.22.1)
project(essentia_rhythm C CXX)

set(ESSENTIA_SRC "" CACHE PATH "Path to the Essentia v2.1_beta5 source tree")
if(NOT ESSENTIA_SRC OR NOT EXISTS "${ESSENTIA_SRC}/src/essentia")
    message(FATAL_ERROR "Set -DESSENTIA_SRC=<Essentia v2.1_beta5 source root>")
endif()
set(ESS_ROOT "${ESSENTIA_SRC}")

file(GLOB_RECURSE ESS_CORE "${ESS_ROOT}/src/essentia/*.cpp")
list(FILTER ESS_CORE EXCLUDE REGEX "/(audiocontext|yamlast|jsonconvert)\\.cpp$")

# 27 registered algorithms: RhythmExtractor2013 + BeatTrackerMultiFeature/Degara closure, including
# header-inline factory dependencies (NoiseAdder, AutoCorrelation, ERBBands, Flux, HFC, IIR, Magnitude,
# MelBands, MovingAverage, Spectrum, TriangularBands). FFT/IFFT are provided by FFTK/IFFTK.
set(ESS_ALGOS
    "${ESS_ROOT}/src/algorithms/essentia_algorithms_reg.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/rhythmextractor2013.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/beattrackermultifeature.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/beattrackerdegara.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/bpmrubato.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/onsetdetection.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/onsetdetectionglobal.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/tempotapdegara.cpp"
    "${ESS_ROOT}/src/algorithms/rhythm/tempotapmaxagreement.cpp"
    "${ESS_ROOT}/src/algorithms/standard/framecutter.cpp"
    "${ESS_ROOT}/src/algorithms/standard/windowing.cpp"
    "${ESS_ROOT}/src/algorithms/standard/fftk.cpp"
    "${ESS_ROOT}/src/algorithms/standard/ifftk.cpp"
    "${ESS_ROOT}/src/algorithms/standard/fftkcomplex.cpp"
    "${ESS_ROOT}/src/algorithms/standard/ifftkcomplex.cpp"
    "${ESS_ROOT}/src/algorithms/standard/scale.cpp"
    "${ESS_ROOT}/src/algorithms/complex/cartesiantopolar.cpp"
    "${ESS_ROOT}/src/algorithms/complex/magnitude.cpp"
    "${ESS_ROOT}/src/algorithms/standard/autocorrelation.cpp"
    "${ESS_ROOT}/src/algorithms/standard/noiseadder.cpp"
    "${ESS_ROOT}/src/algorithms/standard/spectrum.cpp"
    "${ESS_ROOT}/src/algorithms/spectral/erbbands.cpp"
    "${ESS_ROOT}/src/algorithms/spectral/flux.cpp"
    "${ESS_ROOT}/src/algorithms/spectral/hfc.cpp"
    "${ESS_ROOT}/src/algorithms/spectral/melbands.cpp"
    "${ESS_ROOT}/src/algorithms/spectral/triangularbands.cpp"
    "${ESS_ROOT}/src/algorithms/filters/iir.cpp"
    "${ESS_ROOT}/src/algorithms/filters/movingaverage.cpp"
)

add_library(essentia STATIC
    ${ESS_CORE}
    ${ESS_ALGOS}
    "${ESS_ROOT}/src/3rdparty/kiss_fft130/kiss_fft.c"
    "${ESS_ROOT}/src/3rdparty/kiss_fft130/tools/kiss_fftr.c"
)

target_include_directories(essentia PUBLIC
    "${ESS_ROOT}/src"
    "${ESS_ROOT}/src/essentia"
    "${ESS_ROOT}/src/essentia/scheduler"
    "${ESS_ROOT}/src/essentia/streaming"
    "${ESS_ROOT}/src/essentia/streaming/algorithms"
    "${ESS_ROOT}/src/essentia/utils"
    "${ESS_ROOT}/src/3rdparty"
    "${ESS_ROOT}/src/3rdparty/kiss_fft130"
)

target_compile_options(essentia PRIVATE
    -O2
    $<$<COMPILE_LANGUAGE:CXX>:-std=c++11>
    $<$<COMPILE_LANGUAGE:C>:-std=c99>
    -w
    -fPIC
    -D__STDC_CONSTANT_MACROS
)
set_target_properties(essentia PROPERTIES
    CXX_STANDARD 11
    CXX_STANDARD_REQUIRED ON
)

add_library(essentia_rhythm SHARED essentia_rhythm_jni.cpp)
target_compile_options(essentia_rhythm PRIVATE -O2 -std=c++11 -w -fPIC)
target_link_libraries(essentia_rhythm essentia log)
target_link_options(essentia_rhythm PRIVATE
    -Wl,--gc-sections
    -Wl,-s
    "-Wl,--version-script=${CMAKE_CURRENT_LIST_DIR}/exports.map"
)

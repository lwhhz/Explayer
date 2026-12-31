# Essentia rhythm native library（离线节拍预分析）

`jniLibs/arm64-v8a/libessentia_rhythm.so` 是由 Essentia `v2.1_beta5` 的 `RhythmExtractor2013`
（`method=multifeature`，即 `BeatTrackerMultiFeature`）静态裁剪后封装的预编译库，只暴露
`EssentiaRhythmBridge` 的 4 个 JNI 方法（`nativeCreate / nativeFeed / nativeFinish / nativeDestroy`）。
Gradle 构建不会重新编译它；本目录保留 JNI 源码、导出版本脚本、CMake 构建配置和重编说明。

## 许可

- Essentia：AGPLv3（与项目 `LICENSE` 一致），上游 https://github.com/MTG/essentia ，版本 `v2.1_beta5`。
- KissFFT（`src/3rdparty/kiss_fft130`）：BSD-3-Clause，见 `THIRD_PARTY_NOTICES.md`。

## 最小依赖集合（为什么不是只注册 RhythmExtractor2013）

`RhythmExtractor2013 (multifeature)` 内部的 `BeatTrackerMultiFeature` 在 `createInnerNetwork()` 里还会通过
`FrameCutter`（头文件内联创建 `NoiseAdder`）、`OnsetDetection`（`Flux / HFC / MelBands` 等）和
`OnsetDetectionGlobal`（`AutoCorrelation / ERBBands / MovingAverage / IIR` 等）间接创建算法。只按 `.cpp`
里的 `create("...")` 收集会漏掉头文件里的依赖，真机运行时会报
`Algorithm ... could not be configured using default values` / `Identifier 'NoiseAdder' not found in registry`。
本库注册 27 个算法（`FFT` / `IFFT` 由 `FFTK` / `IFFTK` 提供，不单独注册）：

`RhythmExtractor2013`、`BeatTrackerMultiFeature`、`BeatTrackerDegara`、`BpmRubato`、`OnsetDetection`、
`OnsetDetectionGlobal`、`TempoTapDegara`、`TempoTapMaxAgreement`、`FrameCutter`、`Windowing`、`FFTK`、
`IFFTK`、`FFTKComplex`、`IFFTKComplex`、`CartesianToPolar`、`Magnitude`、`Scale`、`AutoCorrelation`、
`NoiseAdder`、`Spectrum`、`ERBBands`、`Flux`、`HFC`、`MelBands`、`TriangularBands`、`IIR`、`MovingAverage`。

另有 `essentia::standard` 核心源码（`src/essentia/**/*.cpp`，排除 `audiocontext.cpp`、`yamlast.cpp`、
`jsonconvert.cpp`）和 KissFFT 的 `kiss_fft.c`、`tools/kiss_fftr.c`。

## 重编步骤（arm64-v8a，Android NDK）

1. 取源码（只拉需要的目录，避免整库 tarball）：
   ```bash
   git clone --depth 1 --filter=blob:none --sparse --branch v2.1_beta5 https://github.com/MTG/essentia.git essentia-src
   cd essentia-src
   git sparse-checkout set src/essentia src/algorithms src/3rdparty src/utils utils
   ```
2. 生成最小算法注册表 `src/algorithms/essentia_algorithms_reg.cpp` 与 `src/version.h`：使用 Essentia 自带的
   `utils/algorithms_info.py`（`get_all_algorithms` + `create_registration_cpp(..., use_streaming=True)` +
   `create_version_h(..., "2.1-beta5", "v2.1_beta5")`），算法名取上面 27 个。
3. 用本目录的 `CMakeLists.txt` 交叉编译（构建脚本不依赖 waf）：
   ```bash
   cmake -S androidApp/src/main/cpp/essentia-rhythm -B <build-dir> \
     -G Ninja \
     -DESSENTIA_SRC=<essentia-src 绝对路径> \
     -DCMAKE_TOOLCHAIN_FILE=<ndk>/build/cmake/android.toolchain.cmake \
     -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static \
     -DCMAKE_BUILD_TYPE=Release
   cmake --build <build-dir> --target essentia_rhythm
   ```
   需要 NDK 28.2.13676358（Clang 19）、CMake 3.22.1、Ninja、C++11（Clang 19 的 libc++ 已移除
   `std::binary_function`，源文件必须按 C++11 编译）。`exports.map` 只导出 4 个 JNI 符号，配合
   `--gc-sections -s` 把 `.so` 压到约 1.38 MB。
4. 将产物复制到 `androidApp/src/main/jniLibs/arm64-v8a/libessentia_rhythm.so`。

## 平台注意事项

- 当前 ABI：`arm64-v8a`，动态依赖仅 `liblog / libm / libdl / libc`（`c++_static` 静态链接）。
- 在 Windows 上若仓库路径含中文，`llvm-ar` 可能因响应文件编码报 `unspecified system_category error`；
  可用 `subst X: <repo>` 映射出纯 ASCII 盘符后再构建，并在收尾执行 `subst X: /D`。
- JNI 层 `nativeFinish` 只接受 44.1 kHz 非空信号；输入上限 `44100 × 480` 采样（8 分钟），计算完立即
  `swap` 释放整曲 PCM。返回 `[bpm, confidence, tickSeconds...]`；`confidence` 原始范围为 `[0, 5.32]`，
  Kotlin 侧 `OfflineRhythmAnalyzer` 归一到 `[0, 1]` 后写入 `RhythmGrid`。
- JNI 方法由 `EssentiaRhythmBridge` 的 `@JvmStatic external fun` 声明，符号名固定为
  `Java_com_kyant_backdrop_catalog_rhythm_EssentiaRhythmBridge_native*`，修改类名 / 包名需同步 `essentia_rhythm_jni.cpp`。

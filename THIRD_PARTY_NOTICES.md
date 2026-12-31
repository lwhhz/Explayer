# Third-party notices

Explayer bundles the following third-party components for local audio tag reading.

## TagLib 2.3.2

- Project: https://taglib.org/ (https://github.com/taglib/taglib)
- License: GNU Lesser General Public License v2.1 or Mozilla Public License 1.1 (dual-licensed).
- Path used by Explayer: **Mozilla Public License 1.1 (MPL-1.1)**.
- Source location: `androidApp/src/main/cpp/taglib-android/third_party/taglib/`.
- License texts: `androidApp/src/main/cpp/taglib-android/third_party/taglib/COPYING.MPL` and `COPYING.LGPL`.
- Modifications: none. TagLib is compiled as a static library and accessed through Explayer's own JNI bridge (`taglib_bridge.cpp`); the bridge is licensed under the project's own license.

## utfcpp

- Project: https://github.com/nemtrif/utfcpp
- License: Boost Software License 1.0 (see `androidApp/src/main/cpp/taglib-android/third_party/taglib/3rdparty/utfcpp/LICENSE`).
- Included as a build-time header-only dependency of TagLib; not modified.

## Essentia 2.1-beta5

- Project: https://github.com/MTG/essentia (tag `v2.1_beta5`).
- License: GNU Affero General Public License v3.0 (AGPLv3), compatible with the project license (`LICENSE`).
- Usage: offline rhythm analysis (`RhythmExtractor2013`, method `multifeature`). A minimal static build is compiled into the prebuilt `androidApp/src/main/jniLibs/arm64-v8a/libessentia_rhythm.so` (arm64-v8a only) and accessed through `androidApp/src/main/cpp/essentia-rhythm/essentia_rhythm_jni.cpp`.
- Modifications: only a minimal algorithm set (27 algorithms, listed in `androidApp/src/main/cpp/essentia-rhythm/README.md`) is registered and compiled; core/algorithm sources are otherwise unmodified. Rebuild instructions and the CMake configuration are in `androidApp/src/main/cpp/essentia-rhythm/`.
- Source availability: this repository is the complete corresponding source of the app; Essentia itself is available from the upstream URL above and its source is not vendored here.

## KissFFT (kiss_fft130)

- Project: https://github.com/mborgerding/kissfft (bundled in Essentia at `src/3rdparty/kiss_fft130`).
- License: BSD-3-Clause (see `COPYING` in the KissFFT source tree).
- Usage: FFT implementation compiled into `libessentia_rhythm.so` for Essentia's `FFTK` / `IFFTK` algorithms; not modified.

## Essentia 2.1-beta5（中文摘要）

- 项目：https://github.com/MTG/essentia（标签 `v2.1_beta5`）；许可证：AGPLv3（与本项目 `LICENSE` 一致）。
- 用途：离线节拍预分析（`RhythmExtractor2013`，`method=multifeature`）。最小静态裁剪后编译为预编译库 `androidApp/src/main/jniLibs/arm64-v8a/libessentia_rhythm.so`，通过 `androidApp/src/main/cpp/essentia-rhythm/essentia_rhythm_jni.cpp` 访问；只注册并编译 27 个算法，源码未改动；重编说明与 CMake 配置见 `androidApp/src/main/cpp/essentia-rhythm/README.md`。
- 附带 KissFFT（`kiss_fft130`）：BSD-3-Clause，用于 `FFTK` / `IFFTK`，未修改。
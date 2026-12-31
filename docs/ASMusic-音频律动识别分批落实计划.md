# ASMusic Expressive 音频律动分批落实计划

> 状态（2026-12-31）：本计划 v1 已获用户批准并执行。批次 1 已完成（代码提交 `ea5fc48`，记录见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 96 节）；批次 2 已完成（代码提交 `c0167e8`，记录见第 97 节）；批次 3 已完成（代码提交 `44c2c31`，记录见第 98 节）；批次 4 已完成（代码提交 `534f9c1`，记录见第 99 节）；批次 5 可选、尚未评估，等用户确认后再决定。
> 已批准的正文如下，执行中各批只追加进度标记、不改范围；如需调整范围会先重新提交计划确认。

依据：`docs/ASMusic-音频律动识别方案调研.md`（2026-12-31 调研结论）。
目标：修复「看不出节奏感、有时完全没反馈」——让律动**先有稳定反馈 → 再对准拍点 → 再有周期性节拍 → 最后放大成看得见的节奏**。
节奏：**每轮只做一批**；每批独立编译、测试、真机走查、写文档，汇报后**停下等用户确认**再开下一批（用户说「继续」才推进；用户要加速时可一轮两批）。

---

## 0. 现状与总体判断

- 链路：`LegacyAudioAnalyzer`（Media3 `AudioProcessor`，31 ms 时域 RMS + 固定 dB 映射）→ `AudioReactivePort` / `AudioEnergyFrame` → `MusicPulseState`（平滑 + 基线上升沿 onset）→ `CoverRipple` / `PlayerArtwork` / `GiantSkipButton`。
- 根因（详见调研文档第 1 节）：
  1. 分析点在 `AudioTrack` 之前，Media3 1.10.2 默认 PCM 缓冲 250–750 ms 被提前写满 → 视觉比声音早 0.25–0.75 s；
  2. 固定 dB 归一化（-46…-4 dB → 0..1）在母带上饱和，`drive` 贴平台 → 没有上升沿、整首无事件；
  3. 31 ms 时域 RMS 抹平瞬态，缺少频域谱通量；
  4. 只有随机 onset，没有速度/拍点相位，视觉幅度也只有 ≤3.4% 缩放 + 1–1.75 s 慢环。

## 1. 批次总览

| 批次 | 主题 | 解决问题 | 主要触及 | 完成后可见信号 |
|---|---|---|---|---|
| **1** | 频域起音特征 + AGC 归一化 | 「没反馈」「随机闪」 | 纯 Kotlin 频谱特征核心、`LegacyAudioAnalyzer`、`AudioEnergyFrame`、`MusicPulseState` | 任何响度的歌：安静段静止，鼓点/人声进入稳定出波纹 |
| **2** | 时间轴对齐（按播放位置取帧） | 「超前 0.25–0.75 s、不踩点」 | 特征流加 `streamMs`/epoch 环形缓冲、`LegacyMusicAdapter` audioPort | 画面与听到的鼓点对齐（误差 ≤ 50 ms），seek/切歌正常 |
| **3** | 因果节拍钟（自相关测速 + PLL） | 「没有周期性、没有节奏感」 | 纯 Kotlin `BeatClock`、特征帧扩展 `beatSeq/bpm/confidence`、`MusicPulseState` | 90–150 BPM 稳定锁定，拍点均匀；封面出现轻微拍点验证 |
| **4** | 视觉映射重做（节拍脉冲 + 快攻慢放包络） | 「幅度太小、看不出」 | `MusicPulseState`、`CoverRhythm`、`PlayerScreen`、`PlayerControls` | 拍点瞬间明显「点头」+ 300–500 ms 短环；弱段只轻微呼吸 |
| **5**（可选） | 离线预分析（Essentia BPM/grid） | 精度上限与收敛期 | native、预分析缓存、端口扩展 | 前四批验收后另行评估，不预先承诺 |

顺序理由：先让「反馈回来」（批次 1）才能在真机验证后续效果；再把时间轴摆正（批次 2）才能谈踩点；然后加节拍钟（批次 3）给周期；最后重做视觉（批次 4）把节奏放大到看得见。

## 2. 各批次详细范围

### 批次 1：频域起音特征 + 自适应归一化（AGC）

**目标**：用 STFT 分频带能量 + 谱通量替换 31 ms 时域 RMS 与固定 dB 映射，起音不再被饱和吞掉。

改动：
1. **新增纯 Kotlin 特征核心**（不依赖 Android；建议放 `expressive-ui/src/main/java/com/asmusic/expressive/ui/audio/`，与 `AudioFormatFormatter` 同包，JVM 单测直接跑）：`SpectralFeatureExtractor`（名称实现时可调）
   - 输入为 mono float 样本流；内部流式攒帧：1024 点 Hann 窗，hop = `sampleRate / 86`（≈11.6 ms，帧率约 86 Hz，与 44.1k/48k/96k 无关）。
   - 每帧：幅度谱 → 按 Hz 归并四带 `low 20–200 / mid 200–2k / high 2k–12k / level 全带`。
   - 频带能量 → dB → **AGC 归一化到 0..1**：参考电平快攻慢放（只·在高于噪声门时更新，静音/底噪段输出 0，避免把底噪放大成满幅）；映射窗口约 18–24 dB（参数实现时用测试调）。
   - **谱通量 ODF**：`Σ max(0, log(1+γ|X_t|) − log(1+γ|X_{t−1}|))`，全带 + 分带各一份；用运行均值/标准差归一为「约 1.0 = 明显起音」的无量纲分数（SuperFlux 式 ±1 bin 最大值滤波视测试效果决定是否加）。
   - **起音峰值挑选在本层按分析帧率完成**（不漏帧）：局部极大 + 阈值（局部均值 + k·σ）+ 60–100 ms 不应期 → `onsetStrength (0..1)`、`onsetBand (0/1/2)`。
   - 无堆分配（预分配数组/环形缓冲，音频线程安全）。
2. `LegacyAudioAnalyzer`：解码 PCM 仍零拷贝旁路不改输出；把 mono 样本喂给特征核心，把输出帧发布到 volatile snapshot。`LegacyPcmFormat` / `onFormatChanged` 行为不变。删除旧的 one-pole RMS + `normalise` 固定 dB 映射。
3. `MusicPorts.kt` 的 `AudioEnergyFrame` 扩展（新字段带默认值，旧构造/Fake 端口不破）：
   `level/bass/mid/treble`（改为 AGC 0..1）、新增 `flux`、`onset`、`onsetBand`、`streamMs`、`silent`（或保留可判静音的信号）；`timestampNanos` 保留。
4. `LegacyMusicAdapter` audioPort：映射新字段（本批仍读最新帧，不做时间轴映射）。
5. `MusicPulseState` 重写 onset 判定：不再用 `drive/rise/baseline`；改为消费 `frame.onset` 生成 `RippleBurst`（strength/band 取特征层结果），`onset` 显示值取脉冲指数衰减；`energy/bass/mid/treble` 平滑保留（批次 4 再改包络）。公开字段对 UI 保持兼容，`CoverRipple` / `PlayerScreen` 本批不改。
6. 测试：
   - 特征核心（expressive-ui JVM 单测）：合成 PCM —— ① 稳态大音量（如 -9 dBFS 正弦/音乐样噪声）能量不长期贴 1.0 平台；② 90/120/150 BPM 短脉冲点击轨在安静母带与响母带（差 12 dB）下都在正确帧位产生起音峰；③ 静音/纯底噪段无 onset、能量归零；④ 响度阶跃 +6 dB 后 1–2 s 内 AGC 恢复稳定。
   - `MusicPulseAndSheetTest` 改为新帧语义（保留「静音无波纹、不同强度/频带波纹、暂停归零」断言，删除旧的 0.18→0.28 阈值用例并换成通量起音用例）。
   - `LegacyAudioAnalyzerTest` 增加：`configure/queueInput` 喂合成 PCM 后能取到按 hop 节奏更新的帧且新字段非零；既有格式发布用例保持通过。

**不做**：时间轴映射、测速/PLL、视觉参数改动。

**验收**：真机（`3B15AV00WL600000`，PLK110 / Android 17）播放强鼓流行、抒情慢歌、纯器乐/氛围各 ≥30 s：弱段不冒泡、鼓点/人声进入稳定触发波纹、不再出现整首无反馈；手机与平板播放页各看一次。

> ✅ 批次 1 状态（2026-12-31）：代码与单测、构建已完成，提交 `ea5fc48`，详见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 96 节。真机走查：平板 `5acc91d4` 上完成（两首流行曲波纹稳定出现、暂停静止、恢复播放/切歌正常、无崩溃）；验收项中的手机 `3B15AV00WL600000` 当次未接入 adb，手机形态与纯器乐/氛围曲走查待设备接入后补做。

---

### 批次 2：时间轴对齐（按播放位置取帧）

**目标**：消除视觉超前 0.25–0.75 s，让特征与「此刻听到的声音」一致。

改动：
1. 特征帧带 `streamMs`（自上次 flush 起的输出 PCM 时间；窗中心口径，统一写死并在测试里固定）；`LegacyAudioAnalyzer` 保留最近约 2 s 的帧环形缓冲（帧约 86 Hz → ≥192 帧），`onFlush` / `onReset` 时 `epoch++`、`streamMs` 归零并清空；提供 `frameAt(streamMs)`、`epoch`、`earliestStreamMs`。
2. `LegacyMusicAdapter` audioPort 的 `sample()`：
   - 读 `MusicRuntime.playerOrNull()?.exoPlayer?.currentPosition`（**真实播放位置**，不是 500 ms ticker 的 `state.positionMs`）；
   - 跟踪 `analyzer.epoch`：epoch 变化时记 `epochBaseMs = currentPosition`（seek 后 `currentPosition` 立即反映目标位置；切歌为 0）；
   - `targetStreamMs = currentPosition − epochBaseMs` → `analyzer.frameAt(targetStreamMs)` → 映射为 `AudioEnergyFrame`；
   - 目标尚未覆盖（新 epoch 追帧中）或不可用时回退最新帧/空帧，不阻塞、不崩溃；
   - `currentPosition` 每 vsync 调用一次（若实测有开销可降到 30 Hz 采样缓存，帧率不影响结果）。
3. 可测性：把「epoch 基准 + 目标流内时间 → 取帧」逻辑做成纯 Kotlin（如 `AudioTimeline` / 环形缓冲类，放 expressive-ui），androidApp 只做读取播放位置的薄封装。
4. 测试（JVM 单测）：正常推进取到旧帧（延迟 = 缓冲深度）；epoch 变化（seek/切歌）基准重置；目标早于最旧帧 / 晚于最新帧的回退；缓冲追赶期间不返回错误帧。
5. 验证：debug 构建日志打印每个 onset 的 `streamMs` 与换算的 `currentPosition` 差值；真机用 120 BPM 点击轨 / 强拍歌，看/录屏确认拍点对齐（目标 ≤ 50 ms）。

**不做**：不改 AudioTrack 缓冲大小（避免 underrun）；不做蓝牙延迟校准 UI；不改视觉。

**验收**：强拍歌曲画面与鼓点同步；seek 后 1–2 拍内恢复；切歌、暂停恢复无旧帧残留。

> ✅ 批次 2 状态（2026-12-31）：代码与单测、构建已完成，提交 `c0167e8`，详见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 97 节。真机走查：平板 `5acc91d4` 上完成（播放/长按拖动 seek/下一首/暂停恢复均按 `currentPosition` 取到目标帧，误差 ≤ 5.65 ms；40 余次起音中只有 seek 瞬间 1 帧按预期回退旧 epoch 最新帧）；验收项中的手机 `3B15AV00WL600000` 与 120 BPM 点击轨当次未接入/未导入，待补做。

---

### 批次 3：因果节拍钟（测速 + PLL 相位锁定）

**目标**：从 ODF 里测出 BPM 并锁定拍点相位，输出周期性的 beat 事件。

改动：
1. 纯 Kotlin `BeatClock`（放在特征核心同包，按分析帧率逐步调用，不漏帧）：
   - 维护 6–8 s ODF 环形缓冲；
   - 约每 0.5 s 做一次归一化自相关（lag 覆盖 60–200 BPM）× 对数高斯先验（中心 ~115–120 BPM、σ≈0.9 octave，参照 Ellis），取峰得候选 BPM；迟滞（连续 2 次胜出且差异 > 3% 才切换）+ 半/倍速消歧（优先 70–160）；
   - PLL：`phase += dt / period`；在预测拍附近窗口用 ODF 峰偏差 `e` 微调 `phase += kp·e`、`period += ki·e`；相位过零发 beat（strength 取该拍 ODF 强度）；置信度 = 自相关峰显著度（0..1）；低置信度不打拍；
   - 静音自动降置信、停止输出；reset 清空。
2. 特征帧扩展：`beatSeq`（自增计数）、`bpm`、`beatConfidence`、`beatStrength`（或 `beatAgeMs`），经 `AudioEnergyFrame` 透传给 UI。
3. `MusicPulseState`：检测 `beatSeq` 变化 → `beatPulse = 1` 并按 τ≈180–220 ms 指数衰减；暴露 `bpm`、`beatConfidence`；切歌/暂停/reset 归零。
4. 最小可见接入：`PlayerArtwork` 封面缩放叠加 `+0.02·beatPulse`（仅用于真机确认「有拍点」，批次 4 会整体重做幅度）。
5. 测试（JVM 单测）：合成 90/120/150 BPM ODF 点击流（带随机强度与噪声）：3–5 s 内锁到 ±1 BPM、拍点相位平均误差 < 30 ms、不误锁倍/半速；静音/白噪/无拍内容 confidence 低且不出 beat；120→126 BPM 渐变 2 s 内跟上；与 `MusicPulseState` 集成（beatPulse 衰减、reset）。

**验收**：真机 90–150 BPM 各类型曲目，日志 BPM 稳定、beat 间隔标准差 < 20 ms；封面有与鼓点一致的轻打点。

> ✅ 批次 3 状态（2026-12-31）：代码、单测、构建与平板真机走查已完成，提交 `44c2c31`，详见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 98 节。与计划正文的实现差异：ODF 环形缓冲 8 s、自相关窗口 4 s（1.5 s 暖机后每 0.5 s 更新一次，lag 覆盖 60–200 BPM），对数高斯先验中心 118 BPM / σ=0.9 octave；半/倍速消歧在 70–160 BPM 内按相关比 0.7 / 0.35 选择；新增「网格支持门」（至少 4 个显著 ODF 峰同相位落在候选周期网格 ±1.5 帧内）只用于未锁定时的准入，防稀疏随机脉冲假锁；已锁定后发拍置信度下限放宽到 0.2（锁定门槛仍 0.3），低于 0.2 连续 3 次（约 1.5 s）才解锁；PLL 用 kp=0.25、ki=0.04、周期相对基准限制在 ±8%；持续静音 1.2 s 清状态、清缓冲并停拍，异常帧间隔（>250 ms 或 <−1 ms）清节奏状态重对时。`SpectralFeatures` / `AudioEnergyFrame` / `LegacyAudioFrame` 新增 `beatSeq / beatStrength / bpm / beatConfidence`，`LegacyMusicAdapter` 输出 `ASMusicRhythm beat ...` 日志。真机走查（平板 `5acc91d4`）：《爱されたくて 爱したいだけ》101.73 BPM（拍间隔 588.16±5.50 ms）、《リビングデッド》120.08 BPM（499.23±5.63 ms，含此前 35 s 弱段，修复后不再断拍）、暂停恢复跨暂停仍落在拍网格、seek 后 epoch 重锚并在约 3.6 s 重锁；走查中发现并修复「强瞬态抬高相对阈值 → 网格支持降到 3 → 已锁定误停拍 1.5 s」的问题（网格支持门只用于锁定准入，并补 `loudTransientDoesNotBreakLockedBeats` 单测）。验收项中的手机 `3B15AV00WL600000`（PLK110）、120 BPM 点击轨与 90–150 BPM 全范围/慢歌/氛围曲当次未覆盖，待设备/素材接入后补做；封面轻打点（+0.02·beatPulse）已在代码接入，目视幅度要等批次 4 重做映射后再确认。批次 4 预告：视觉映射重做（快攻慢放包络 + 节拍脉冲短环 + 封面/大跳转按钮放大），等用户确认后再开始。

---

### 批次 4：视觉映射重做（双层：节拍脉冲 + 快攻慢放包络）

**目标**：把「踩点」放大到肉眼明显，同时不破坏 M3 Expressive 质感与既有动效规则。

改动：
1. `MusicPulseState`：
   - 包络改快攻慢放：attack τ≈15–30 ms、release τ≈150–300 ms（bass/mid/treble/level）；`onset` τ≈120 ms；`beatPulse` τ≈180–220 ms；
   - `ripples` 改由 beat 驱动：每次 beat 一枚**短促环**（寿命 300–500 ms、scale 1.03→1.12–1.20、alpha ≤ 0.7、强度取 beat strength、色带取该拍主导频带，沿用 primary/tertiary 配色）；onset 只作更短更小的点缀（可选保留）；
   - 删除旧的 1.05–1.75 s 慢环参数。
2. `CoverRhythm.kt` 按新参数绘制。
3. `PlayerScreen.kt` / `PlayerControls.kt`：
   - 封面：`scale = breathScale × (1 + 0.025·energy + 0.06·beatPulse + 0.015·onset)`（幅度以真机目测微调，目标拍点明显但不夸张、不被 `PlayerStage` 裁切）；
   - `GiantSkipButton` 同步跟随（幅度略小）；
   - 保持 `artworkAnimationsActive`（暂停/歌词页关闭动画）、`reduceMotion` 时归零的既有规则不变。
   - 注意手机与平板共用 `PlayerArtwork`，两形态真机都要走查（平板 dock / 手机 stage）。
4. 测试：`MusicPulseAndSheetTest` 更新——beatPulse 衰减曲线、包络上升快于下降、ripple 寿命/数量上限、deactivate 归零；Robolectric 现有播放页用例保持通过。

**验收**：手机 + 平板真机：强拍歌拍点「点头」明显、短环利落；弱段只轻微呼吸；暂停、歌词页打开、减少动态时静止；无裁切、无掉帧。

> ✅ 批次 4 状态（2026-12-31）：代码、单测、构建与平板真机走查已完成，提交 `534f9c1`，详见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 99 节。与计划正文的实现差异：包络取 attack τ=0.02 s / release τ=0.22 s，onset τ=0.12 s 且改为先衰减再触发；`ripples` 仅由 beat 驱动，寿命 `0.30 + 0.18×strength`（0.30–0.48 s）、`MAX_RIPPLES=4`，色带取该拍最新起音主频带近似（`frame.onsetBand`）；`CoverRhythm` 起始 scale 1.03、max `1.12+0.08×strength`、三次方 ease-out、alpha `(1−phase)^1.15×(0.34+0.34×strength)≤0.7`、描边 `2.6dp×(0.8+0.45×strength)`；seek/reset 的 `beatSeq=0/strength=0` 只对齐序号不补发旧拍；封面与 `GiantSkipButton` 按计划公式接入。真机走查（平板 `5acc91d4`）：强拍曲《千金胧梦》约 147.9–149.9 BPM 稳定出拍，播放截图可见封面外单条短环、暂停两帧封面区像素差 0、歌词页全高停靠无封面动效、长按 seek 后 `epoch=19` 重锚且无旧环残留并重锁 148.1 BPM；弱曲《ロスタイム》未锁定 beat 时只有轻微呼吸、无短环（两帧封面区平均像素差约 2.7/255）。手机 `3B15AV00WL600000` 当次未接入、系统「减少动态」开关未实切、18 帧连拍受 `screencap` 时间戳粒度影响未做严格相位量化，待补；批次 5 可选，等用户确认本批真机听感后再评估，不自动开始。

---

### 批次 5（可选，前四批验收后再定）：离线预分析

- 仅当实时方案验收后仍觉精度不足时再评估：Essentia lightweight（AGPLv3，与项目许可一致）交叉编译进 NDK，对本地/下载/缓存曲目预计算 BPM + beat 时间戳落库；播放时优先用离线网格，在线未知曲回退实时节拍钟。
- 单独立项评估：APK 体积、耗时、存储字段、失败回退；本轮不承诺实施。

> ✅ 批次 5 状态（2026-12-31）：代码、单测、构建与手机真机走查已完成，提交 `8f32b28`，详见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 100 节。实现与计划的差异：原生库只保留 arm64-v8a 预编译 `libessentia_rhythm.so`（1,381,536 B，JNI 源码/CMake/重编说明在 `androidApp/src/main/cpp/essentia-rhythm/`），由 Essentia `v2.1_beta5` 的 `RhythmExtractor2013 (multifeature)` 最小裁剪 27 个算法（含头文件内联创建的 `NoiseAdder / AutoCorrelation / ERBBands / Flux / HFC / IIR / Magnitude / MelBands / MovingAverage / Spectrum / TriangularBands`）并静态链接 `c++_static`；`RhythmPcmDecoder` 用 `MediaExtractor + MediaCodec` 解码本地/已下载/缓存导出曲目（PCM 16-bit / float、多声道下混、`StreamingMonoResampler` 流式重采样到 44.1 kHz、上限 480 s / 44100×480 采样），在线流继续回退实时节拍钟。`OfflineRhythmAnalyzer` 过滤非有限/负拍点、要求至少 4 拍与有效 BPM，并把 Essentia `BeatTrackerMultiFeature` 的原始 confidence `[0, 5.32]` 归一到 `[0, 1]`；`RhythmGridStore` 落盘 `filesDir/rhythm_grids/<sha256>.json`（键含格式/引擎版本 + URI + 字节数 + 修改时间，400 文件上限、30 天过期）；`RhythmGridManager` 后台单线程队列自动取消旧任务、内存缓存 32 首、磁盘命中 `costMs=0`、失败/取消只记 `offline fallback` 不打断播放；`LegacyMusicAdapter` 在 `RhythmGridClock` 有效且与当前曲目匹配时优先用离线网格，否则回退实时 `BeatClock`，两者共用单调递增的 `beatSeq`，切换只重锚不补发假拍。APK 体积：release 25,621,561 B（1.4.18 基线 25,133,992 B，增加约 476 KiB；`.so` 在 APK 内 1,381,528 B / 压缩后 469,031 B），debug 53,216,099 B。耗时：手机真机（PLK110，`3B15AV00WL600000`）本地 WAV 228.6 s / 256.4 s / 269.6 s / 266.0 s 曲目端到端（解码 + 重采样 + Essentia + 落盘）4.63 s / 3.89–4.79 s / 4.81 s / 3.94 s（约 49–68 倍实时），后台执行不阻塞播放；存储约 3–5 KB/曲（JSON 中每拍约 8 B），400 条上限约 1.5–2 MB。失败回退：原生库加载失败、解码失败、短于 0.5 s、长于 8 分钟、引擎无有效结果、缓存损坏或版本不符都会落到实时节拍钟。真机走查（手机 `3B15AV00WL600000` / PLK110 / Android 17）：本地 WAV 分析输出离线拍点、重启后磁盘命中、播放时离线拍点间隔与 BPM 一致、暂停/恢复、长按拖动 seek 重锚、切歌自动分析下一首均通过；在线流（每日精选、二次元歌单）无离线网格，日志 `source=realtime` 回退正常。已知未单独验证：已缓存但未下载的 `PlaybackCache` 曲目导出路径（代码已接，真机未命中该路径）、平板形态（本批未接入平板）、逐帧录屏相位量化。本轮到此停下，等用户确认后再决定是否发布。

---

## 3. 每批固定工作流与完成门槛

1. **开工**：记录当前 `HEAD`，按仓库惯例建备份分支/标签（如 `backup/expressive-pre-rhythm-b1-<日期>`），每批独立提交、可单独 revert。
2. **范围**：只做本批，不夹带下一批的改动；不做用户未要求的重构或无关修复。
3. **本地验证**（Windows PowerShell，`.\gradlew.bat`）：
   - `:expressive-ui:ktlintCheck`、`:expressive-ui:verifyExpressiveBoundary`、`:expressive-ui:testDebugUnitTest`
   - `:androidApp:ktlintExpressiveSourceSetCheck`、`:androidApp:ktlintTestExpressiveSourceSetCheck`、`:androidApp:testExpressiveDebugUnitTest`、`:androidApp:assembleExpressiveDebug`
   - 新增/改动文件不留 ktlint 新告警；既有存量告警不动。
4. **真机走查**：`adb -s 3B15AV00WL600000 install -r` 安装 expressiveDebug（PLK110，Android 17 / API 37）；手机与平板形态都走查：真实播放、切歌、seek、暂停、减少动态、歌词页打开/关闭；截图留档。
5. **文档**：`docs/ASMusic-M3-Expressive-Redesign.md` 增补对应小节（回退点、改动、验证结果、已知限制）；`docs/ASMusic-音频律动识别方案调研.md` 勾选落实情况。
6. **汇报并停下**：说明本批改动、自动化与真机结果、遗留风险与下一批范围，**等用户确认后才开始下一批**。

## 4. 风险与回退

- **批次 1**：DSP 增加音频线程 CPU（1024 点 FFT ~86 Hz，预计单核百分之几）——预分配、零 GC、无日志；`BasePassthroughTap` 仍只旁路不改样本。若真机出现卡顿/underrun，回退该批提交。
- **批次 2**：epoch 基准若与真实播放位置存在偏差会带来固定偏移——先用 debug 日志在真机实测校准；不可靠时回退到「最新帧」（批次 1 行为），不影响稳定性。
- **批次 3**：测速可能误锁半/倍速或噪声误报——置信度阈值 + 迟滞 + 半倍速消歧；低置信度退回仅包络/onset。
- **批次 4**：视觉过冲/裁切/掉帧——先真机量像素再定幅度；减少动态、暂停、歌词页规则逐项回归。

## 5. 待确认

- 默认节拍：**每轮一批，批后停下等确认**。若想调整（比如一轮两批、调换批次顺序、跳过批次 4 的某部分），在批准或汇报时告知即可。

# ASMusic Expressive 音频律动识别方案调研

> 日期：2026-12-31
> 范围：音乐律动（节拍 / 起音）识别算法选型、播放页律动视觉的映射与同步方案。
> 结论先行：当前"看不出节奏感、有时完全没反馈"不是模型不够高级，而是**时间轴错位 + 固定 dB 归一化饱和 + 时域 RMS 特征抹平起音 + 没有节拍/速度概念**四件事叠加。修复顺序应是：先解决同步与特征，再给视觉加"节拍钟"。

---

## 1. 现状链路与问题定位

当前实现（读代码结论）：

```
Media3 DefaultAudioSink → LegacyAudioAnalyzer(AudioProcessor)
  每 sampleRate/32（约 31 ms）一块 PCM：单声道平均 → 180 Hz / 1.8 kHz 一阶低通分三频段 RMS
  → 固定 dB 映射 normalise(rms, gain) = (20·log10(rms·gain) + 46) / 42，钳在 0..1
  → volatile snapshot（约 32 Hz）
UI MusicPulseState（每帧 60 Hz 读 snapshot）
  → 一阶平滑 α = 1 - exp(-16·dt)（≈62 ms）
  → drive = max(level, bass, mid·0.92)，自适应基线（攻击 1.1/s、释放 0.4/s）
  → onset 条件：rise > 0.025 && drive > baseline + 0.052 && drive > 0.22 && gap > 0.11 s
  → RippleBurst 寿命 1.05–1.75 s；onset 指数衰减 τ ≈ 192 ms
视觉 CoverRipple + 封面缩放
  → 封面 scale = 1 + 0.012·energy + 0.022·onset（最大约 3.4%）
  → 波纹从 1.015 扩到 1.28–1.58 倍，1–1.75 s 慢速扩散，alpha 上限 0.76
```

### 1.1 为什么"看不出节奏感"

1. **时间轴错位（最致命）**：`AudioProcessor` 位于 `AudioTrack` 之前，拿到的是"即将写入音频缓冲区的 PCM"，不是"此刻正在响的声音"。
   Media3 1.10.2 的 `DefaultAudioTrackBufferSizeProvider` 默认 PCM 缓冲为
   `constrain(4 × minBufferSize, 250 ms, 750 ms)`，播放时 AudioTrack 会被预先写满，因此分析帧比实际出声**超前约 0.25–0.75 s**（蓝牙还要再加耳机链路延迟）。
   视觉先于鼓点半秒左右，人眼只会觉得"乱动/不搭"，不会觉得"踩点"。
2. **没有速度与相位，只有随机事件**：`MusicPulseState` 只做 onset（事件）检测，没有任何 tempo（BPM）估计或节拍相位跟踪，所以输出的是"随机的环"而不是"周期性的打点"。人眼读出节奏靠的是可预测的周期 + 拍点上的重音，随机 onset 再多也读不出节奏。
3. **视觉幅度本身太小、太慢**：封面最大只有 3.4% 缩放；onset τ≈192 ms 一闪而过；波纹寿命 1–1.75 s，叠在一起像慢速呼吸而不是节拍脉冲。

### 1.2 为什么"有时候完全没有任何反馈"

1. **固定 dB 归一化饱和**：母带 RMS 常在 -14…-9 dBFS，映射后 `level ≈ 0.76–0.86`；`bass` 额外 ×1.6 增益后经常直接钳到 1.0；`mid ×1.3` 同理。
   `drive = max(level, bass, mid·0.92)` 长时间贴在 1.0 平台 → `rise = drive - previousDrive` 恒为 0 → 永远不满足 `rise > 0.025` → 整首歌一个 ripple 都不发，只剩 1.2% 的"呼吸"（能量值同样贴平台，肉眼不可见）。
   反过来，1 dB 的能量起伏只折合 0.024 的归一化值，比阈值 0.025 还小，动态小的歌几乎必不触发。
2. **31 ms 时域 RMS 抹平瞬态**：底鼓/军鼓的起音只有十几到几十毫秒，31 ms 块的 RMS 平均后起伏被大幅压平；再经过 UI 侧 62 ms 低通，起音上升沿更加钝。
3. **自适应基线 + 绝对门限在饱和区失效**：基线缓慢跟随（攻 1.1/s、释 0.4/s），而阈值要求同时高出基线 0.052 且有 0.025 的上升沿——在"贴平台"的输入上两个条件几乎不可达。

---

## 2. 调研：律动识别可以拆成三层

| 层 | 问题 | 典型输出 | 对视觉的作用 |
|---|---|---|---|
| A 起音检测 onset detection | 什么时候出现新的声音事件 | 每帧 ODF 强度 + onset 事件 | 重音、闪烁、瞬态强调 |
| B 速度与节拍 tracking | 多快、拍点在哪、下一拍何时 | BPM、beat 相位、beat 事件 | **节奏感**（周期性脉冲） |
| C 映射与同步 mapping & sync | 视觉何时动、动多大 | 包络、脉冲、延迟补偿 | 踩不踩得准、看不看得出来 |

### 2.1 起音检测（onset detection）

**① 时域能量法（经典可视化器做法）**
MilkDrop / projectM 一类的做法：取约 1024 样本的"即时能量"，与过去约 1 秒（≈43 块）的历史均值比较，阈值用历史方差加权（`C = a·var + b`），超阈值即判拍；并维护 `bass / mid / treb` 及衰减平滑版 `bass_att / mid_att / treb_att` 供预设使用，另有 0–5 的 beat sensitivity 可调。
优点是零成本，缺点是阈值敏感、弱起音和渐强段漏检，且只给"拍"不给速度。

**② 频域谱通量（Dixon 2006，行业默认）**
STFT（常用 1024–2048 点 Hann，hop 256–512）→ 幅度取 log 压缩 `log(1 + γ·|X|)` → 相邻帧只在"变大"的 bin 上半波整流求和 `Σ max(0, Y(n,k) − Y(n−1,k))` → 减去滑动均值得到 novelty，再用"局部均值 + δ·标准差"做自适应阈值峰值挑选。
对鼓点、人声进入、段落抬升都灵敏，计算量很小（1024 点 FFT 以 ~90 Hz 跑，手机单核百分之几）。

**③ SuperFlux（Böck & Widmer 2013，谱通量的改进）**
把"上一帧"沿频率轴做 ±1 bin 的最大值滤波后再比：`SF*(n) = Σ H(X(n,m) − max(X(n−μ, m−1..m+1)))`，显著减少颤音/音高滑动造成的误报。

**④ 分频带计算**
低（20–200 Hz，底鼓/贝斯）、中（200–2000 Hz，人声/军鼓）、高（2–12 kHz，踩镲/气声）各自算通量与包络，才能区分"这一下是鼓还是镲/人声"，也决定视觉用哪个频段做反应。

**⑤ 工程经验值**
Three.js 音频可视化教程的实践：低频 bin 的谱通量与滑动均值比较，超过约 1.7 倍且距上次至少 ~220 ms 才判拍；FFT 用 256/512 点对视觉足够、延迟更低。

**现成实现参考**

- aubio（C，GPLv3）：多种 ODF（energy / HFC / complex / phase / specdiff / specflux / KL / MKL）；默认 ODF 帧率约 11.6 ms，起音要在 30 ms 内检出才能不显延迟。
- TarsosDSP（纯 Java，GPL）：`PercussionOnsetDetector` 用频谱幅度 dB 增幅阈值 + 灵敏度，源自 VAMP/Queen Mary 示例；可在 Android 直接跑，但年代久、精度一般，适合原型/参考。
- Beat-and-Tempo-Tracking（ANSI C，实时因果）：STFT 谱通量 + 运行均值/标准差阈值 + 速度估计 + 拍点预测，结构清晰，适合作为自研蓝本。

### 2.2 速度与节拍跟踪（tempo & beat tracking）

**速度估计**：对 ODF 做自相关或梳状滤波器（comb filter）共振，找到周期性最强的 lag → BPM。
Ellis 2007 的经典做法是自相关 × 对数高斯先验权重（人类有偏向 ~120 BPM 的节拍偏好），再做动态规划找拍点；librosa `beat_track` 即此方法，madmom 提供 ACF / CombFilter / DBN 三种直方图模式。

**因果（实时）节拍跟踪**

- **aubio tempo**：Davies & Plumbley 的因果节拍跟踪（ODF 11.6 ms 分辨率，每 ~1.5 s 做一次节拍分析，只用过去信息），是实时场景的老牌方案；代价是速度/相位需要几秒收敛。
- **BeatNet（ISMIR 2021）**：因果卷积 + 循环网络（CRNN）输出 beat 激活，再用两级粒子滤波在线跟踪 beat / downbeat / tempo；提供 realtime / online / offline 模式。论文给出的在线 beat tracking F-measure：GTZAN 75.44 vs aubio 57.09，Ballroom 77.41 vs 56.73——精度明显高出一档，但依赖 PyTorch 模型，端上需要转 ONNX/TFLite。
- **PLL 相位锁相（自研最省力）**：测出 BPM 后，用 ODF 能量对拍点相位做闭环微调（每个预测拍到来前先"预告"，附近 ODF 峰来纠正相位/周期）。几十行代码，输出稳定的周期性 beat 事件，足以驱动视觉。

**离线/非因果节拍跟踪（精度天花板，适合预分析）**

| 方案 | 许可/语言 | 精度参考 | 速度参考 | 是否适合手机实时 |
|---|---|---|---|---|
| Ellis DP（librosa `beat_track`） | ISC / Python | tempo 精确率 74% | <0.1 s / 分钟（笔记本） | 离线可以，实时不行 |
| Essentia `RhythmExtractor2013`（multifeature / degara） | AGPLv3 / C++，官方支持 Android 交叉编译 | tempo 精确率 74%（允许半/倍 100%） | 0.8 s / 分钟（笔记本） | 适合**离线预分析** |
| madmom RNN / DBN | BSD 类 / Python + Cython | 离线第一梯队（GTZAN F1 约 79–81，BeatNet+DBN 80.64） | 重 | 仅离线/研究 |
| BeatNet（在线粒子滤波） | 开源 Python | GTZAN 在线 F1 75.44 | 端上需导出模型 | 可选进阶 |
| Beat This!（2024，Transformer） | 研究代码 | GTZAN F1 89.1，tempo 精确率 89% | 2.3 s / 分钟（笔记本） | 仅离线预分析 |
| Superpowered Analyzer | 商业闭源 SDK | 标称 BPM + beatgrid、波形分析 | 原生快 | 需付费授权 |

> 备注：本项目为 AGPLv3，GPLv3 / AGPLv3 库（aubio、Essentia、TarsosDSP）在许可层面不存在冲突（需按合规确认）。

### 2.3 视觉映射与同步（怎么让眼睛"看见"节奏）

1. **双层模型：连续包络 + 离散节拍脉冲**。可视化实践里，连续信号（bass/mid/treble 的 attack/release 包络）负责"呼吸"和质感，节拍是单独的离散层——每次 beat 触发一次脉冲，指数衰减回落到基线；两者参数分开调。经验值：短攻（10–30 ms）+ 长释（150–600 ms）的包络最"有质感"；打击类可用 10 ms / 80 ms，氛围类 300 ms / 1200 ms。
2. **脉冲幅度要大到看得见**：踩点时 scale/punch 至少 5–10%，衰减 τ 150–250 ms；常驻呼吸 2–4%；再配合光环/描边等离散元素，每个 beat 一次短促爆发（300–500 ms），而不是 1 秒以上的随机扩散环。
3. **同步补偿是"踩点"的前提**：成熟可视化器都提供延迟参数——例如 KaleidoscopeEnhanced 的 `latencyLead` 默认 +50 ms（有线扬声器），电视 50–150 ms、蓝牙耳机 150–250 ms，可调至 +250 ms 或负向 −500 ms 去延迟；还提供"跟着听到的音乐打拍子"自动校准。学术侧也有用 beat lookahead 把决策线前移来抵消系统延迟的零延迟节拍跟踪方案。
4. **最精确的同步**：把"真正写到声卡的 PCM"按帧镜像给可视化（如 Velo Visualiser 用 MediaCodec → C++ Oboe 自己的输出链路，端到端 15–25 ms）。我们的链路里对应做法是用播放位置去索引分析帧，见 3.1。

---

## 3. 针对 ASMusic 的推荐方案

### 3.1 第一步（不改架构，收益最大）：修同步 + 换特征

**A. 修时间轴**

- 分析帧不再"最新即所见"。每帧分析结果带上"输出 PCM 帧计数/流内时间"戳，UI 每帧用 `player.currentPosition` 映射到对应分析帧再消费（`currentPosition` 来自 AudioSink 的播放头，约等于此刻听到的位置）；等价做法是按实测 lead 延迟消费。
- 若想先小改：用 `DefaultAudioSink.Builder.setAudioTrackBufferSizeProvider(...)` 把 PCM 缓冲固定到较小值（如 250 ms）并按 `缓冲时长 − 块延迟` 做固定延后再试；但**根治仍应基于播放位置映射**，否则换机、换蓝牙、网络抖动都会跑偏。

**B. 重写 `LegacyAudioAnalyzer` 的特征提取**

- 单声道混合 → 1024 点 Hann STFT，hop 512（44.1 kHz 下约 11.6 ms/帧，~86 帧/秒；想更低延迟可 512 点 / hop 256）。
- 频带能量：低 20–200 Hz、中 200–2000 Hz、高 2k–12k Hz（可选再分 presence）。
- **谱通量 ODF**：`Σ max(0, log(1+γ|X_t|) − log(1+γ|X_{t−1}|))`，分频带各算一份；建议加入 SuperFlux 的 ±1 bin 最大值滤波抗颤音误报。
- **自适应增益（替代固定 dB 映射）**：dB 能量减去缓慢跟随的参考电平（快攻慢放的峰值/高分位跟踪，例如 `ref = max(db, ref − leak)`，`norm = clamp((db − (ref − 18 dB)) / 18, 0, 1)`）→ 无论母带响度如何都打满 0..1，不再饱和。
- 输出帧结构：`{ 各频带能量(0..1), 各频带通量, 全带 ODF, 原始峰值, 流内时间戳 }`，时间戳必须带上。
- 纯 Kotlin 手写 radix-2 实数 FFT 足够（1024 点、~90 次/秒），不必上 NDK；若要复用现有 CMake 也可以。

### 3.2 第二步：加"节拍钟"（tempo + 相位）

- 维护 6–8 秒 ODF 环形缓冲（~86 Hz），约每 0.5 秒做一次归一化自相关，lag 覆盖 60–200 BPM，乘以 ~110–120 BPM 为中心的对数高斯先验（Ellis 做法），取峰得 BPM；加迟滞/防抖，必要时做倍速/半速归一。
- **PLL 相位跟踪**：相位按 `phase += dt / period` 推进；每帧在预测拍附近 ±60–80 ms 找 ODF 峰，`phase += kp·e`、`period += ki·e` 缓慢纠偏；相位过零即发 `BeatEvent(bpm, strength, confidence)`。低置信度（前奏/氛围/纯人声）时自动退回成"仅包络 + onset"。
- 输出给 UI 的 `MusicPulseState` 建议分成：
  - `beatPulse`：beat 触发的 1→0 指数衰减（τ 150–250 ms），驱动封面 1.00→1.05–1.10 的缩放冲击（用 spring / `graphicsLayer`，注意与现有 `breathScale` 叠加顺序）；
  - `bass/mid/treble`：快攻慢放包络（攻 15–30 ms、释 150–300 ms），驱动 2–4% 的常驻呼吸与配色/高光；
  - `onset`：重音/切分（τ 120–150 ms）；
  - 波纹改为"拍点爆一次短环"（300–500 ms、更快更亮），随机 onset 环降为点缀；低/中/高频段决定环的颜色/形状。
- 每次拍点有可预测的"打点"，才是用户说的"节奏感"；能量包络只负责让画面不"死"。

### 3.3 第三步（可选）：离线预分析提升准确率

- 对本地文件 / 已下载 / 已缓存曲目，用 Essentia `RhythmExtractor2013`（AGPLv3、支持 Android NDK 交叉编译，官方轻量构建）离线算出 BPM + beat 时间戳并落库缓存；播放时有精确网格就直接用（无收敛期、无漂移），在线流/未知曲退回实时节拍钟。预算：每首歌几百毫秒到 1 秒，只需一次。
- 若追求在线 SOTA 精度，可将 BeatNet 导出为 ONNX/TFLite 在端上跑；不建议一上来就做（模型体积、功耗、集成成本都远高于前两步）。

### 3.4 不建议 / 注意事项

- 系统 `android.media.audiofx.Visualizer`：需要 `RECORD_AUDIO` 权限、8-bit FFT、数据质量和频率受限——现有 PCM 旁路方案更好，不要改回去。
- 不要把 aubio 或 Essentia 直接作为实时主引擎：aubio 许可/老旧/测速收敛慢，Essentia 体量大且本来就是离线 extractor；TarsosDSP 只适合对拍原型。
- 不要只靠"调低阈值"来救现在的实现：饱和输入下滑动均值/上升沿始终上不去，只会从"没反应"变成"乱闪"。
- 现有 `MusicPulseAndSheetTest` 里构造的是 0.18→0.88 的阶跃输入，掩盖了真实母带的饱和问题；单测应改为"持续 0.85 平台上叠加 1 dB 鼓点"这类真实形态。

---

## 4. 验收与验证建议

- **离线单元测试**：用合成点击轨（90 / 120 / 150 BPM 的 1 kHz 短脉冲 + 底噪）喂特征流，断言 BPM 锁定误差 < 2%、beat 时刻误差 < 30 ms（±70 ms F-measure > 0.9）、静音段无事件。
- **真机同步误差**：播放 120 BPM 点击轨并录屏（或 log 每个 beat 事件的 `System.nanoTime` 与对应帧），按"听到的咔哒声与画面闪烁的帧差"测，目标 ≤ 50 ms（1× 播放、有线输出）。测试设备按项目约定：PLK110（adb 序列号 `3B15AV00WL600000`）。
- **曲库抽检**：流行/电子（强拍）、抒情慢歌（弱拍）、纯器乐/氛围（应变回包络）、现场版（变速）。每类记录：30 秒内 beat 数与目测数、是否有"无反应"时段。
- **量化指标**：onset F1（±50 ms）、beat F1（±70 ms）、sync error（ms）、响应幅度（封面 scale 峰谷差 ≥5%）。

---

## 5. 参考资料

- 谱通量 / 起音定义：https://www.hajim.rochester.edu/ece/sites/zduan/resource/WiSSAP2023/WiSSAP2023_MusicRhythmAnalysis_ZhiyaoDuan.pdf
- SuperFlux / 谱通量：http://www.shturl.cc/1e4357ccc4e63fca984ba33bc1552702
- onset + tempo + beat 全流程 JS 实现：https://github.com/audiojs/beat
- Three.js 音频可视化实践（低频 flux、1.7× 均值、220 ms 间隔）：https://www.shanebrumback.com/tutorials/interactive-audio-driven-particle-systems.html
- 经典能量拍点检测（1024 样本、1 秒历史均值/方差）：https://melodash-docs.readthedocs.io/en/latest/audio_analysis/audio_implementation.html
- projectM 预设音频变量（bass/mid/treb/bass_att 等）：https://github.com/projectM-visualizer/projectm/wiki/Preset-Authoring-Guide
- projectM beat sensitivity：https://github.com/projectM-visualizer/projectm/wiki/User-Manual-(Standalone,-v3.1.x)
- aubio 因果节拍跟踪（Davies & Plumbley）：https://aubio.readthedocs.io/en/latest/cli.html
- aubio 论文（11.6 ms ODF、1.5 s beat 分析、30 ms 起音目标）：https://aubio.org/articles/davies05aesbeattracking.pdf
- Ellis 2007 动态规划节拍跟踪：https://www.hajim.rochester.edu/ece/sites/zduan/teaching/ece472/reading/Ellis_2007.pdf
- BeatNet 论文（在线 F-measure 对比）：https://arxiv.org/html/2108.03576v1
- BeatNet 代码：https://github.com/mjhydri/BeatNet
- madmom DBNBeatTrackingProcessor：https://madmom.readthedocs.io/en/v0.16.1/modules/features/beats.html
- Essentia RhythmExtractor2013：https://mtg.github.io/essentia.js/docs/api/EssentiaExtractor.html
- Essentia（AGPLv3）：https://github.com/MTG/essentia
- 实测基准（Beat This / Essentia / librosa 对比）：https://genflick.com/blog/beat-tempo-and-song-structure-detection-benchmark-2026-10-02
- TarsosDSP：https://github.com/JorenSix/TarsosDSP/
- Beat-and-Tempo-Tracking（实时因果 C 库）：https://github.com/michaelkrzyzaniak/Beat-and-Tempo-Tracking/
- 包络跟随与离散节拍层（attack/release 经验值）：https://sonicweaver.com/blog/audio-reactivity-controls-explained
- 可视化延迟补偿与打拍校准：https://github.com/reneweller-coding/KaleidoscopeEnhanced
- Zero-latency beat tracking（beat lookahead）：http://www.shturl.cc/43472c031507901ab6e8d08fff8194d6
- Media3 1.10.2 默认 PCM 缓冲 250–750 ms：https://raw.githubusercontent.com/androidx/media/1.10.2/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/audio/DefaultAudioTrackBufferSizeProvider.java
- Media3 默认缓冲公式与 1.11 改为固定 500 ms 的讨论：https://github.com/androidx/media/issues/3210
- Superpowered Analyzer（商业 BPM/beatgrid）：https://docs.superpowered.com/reference/latest/analyzer?lang=js
- 低延迟可视化（PCM 镜像，端到端 15–25 ms）：https://github.com/rorygallagher2024/velo-visualiser

---

## 6. 分批落实状态（2026-12-31 起）

分批计划见 `docs/ASMusic-音频律动识别分批落实计划.md`（用户已批准；每轮只做一批，汇报后停下等确认再开下一批）。

| 批次 | 主题 | 状态 | 落点 |
|---|---|---|---|
| 1 | 频域起音特征 + AGC 归一化 | ✅ 已完成（代码提交 `ea5fc48`） | `SpectralFeatureExtractor`、`LegacyAudioAnalyzer`、`AudioEnergyFrame`、`MusicPulseState`；记录见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 96 节。与 3.1 B 的实现差异：AGC 用对称 τ=1.5 s EMA 参考电平 + 24 dB 窗口（中心 0.7），谱通量用 z-score 归一（方差下限 0.25、前 52 帧 Welford 暖机、`z ≥ 3.0` 且 `rawFlux > max(0.05, 2×均值)`、不应期 70 ms），未加 SuperFlux ±1 bin 最大值滤波；起音峰值延后一帧确认，主频带按 flux/bin 数比较。 |
| 2 | 时间轴对齐（按 `currentPosition` 取帧） | ✅ 已完成（代码提交 `c0167e8`） | `AudioTimeline`（`expressive-ui` 纯 Kotlin）、`LegacyAudioAnalyzer`、`LegacyMusicAdapter`；记录见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 97 节。实现细节：环形缓冲 256 帧（约 3 s），`onConfigure/onFlush/onReset` 都会 `epoch++` 并清空；每 epoch 首次取帧时以当次 `currentPosition` 锚定 `baseMs`，`target = max(0, position − baseMs)` 二分取最近帧，越界钳到最旧/最新帧（空缓冲回退最新帧）；`LegacyMusicAdapter.audioPort` 调 `analyzer.frameAtPlaybackPosition(positionMs)`，透传 `latestMs` 并输出 `ASMusicRhythm` 日志（`epoch/streamMs/latestMs/positionMs/baseMs/targetMs/diffMs`）。 |
| 3 | 因果节拍钟（自相关测速 + PLL） | ✅ 已完成（代码提交 `44c2c31`） | `BeatClock`（`expressive-ui` 纯 Kotlin，8 s ODF 环形缓冲 / 4 s 自相关窗口 / 1.5 s 暖机后每 0.5 s 更新，60–200 BPM + 118 BPM·σ0.9 octave 对数高斯先验 + 半/倍速消歧 + 抛物线插值；未锁定需连续 2 次一致且网格支持 ≥4 才锁，锁定后 0.2 置信度滞回、低于 0.2 连续 3 次解锁，PLL kp=0.25 / ki=0.04 / 周期 ±8%；静音 1.2 s 清状态停拍）、`SpectralFeatureExtractor`、`MusicPorts`、`MusicPulseState`（`beatPulse` τ=200 ms、`bpm`、`beatConfidence`）、`PlayerArtwork`（+0.02·beatPulse）；记录见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 98 节。与 3.2 的实现差异：网格支持门只用于锁定准入（真机发现强瞬态会把相对阈值抬高、已锁定后被误判弱段停拍 1.5 s），已锁定后仅按置信度下限 0.2 滞回与 3 次宽限解锁；`LegacyMusicAdapter` 输出 `ASMusicRhythm beat` 日志。 |
| 4 | 视觉映射重做（节拍脉冲 + 快攻慢放包络） | ✅ 已完成（代码提交 `534f9c1`） | `MusicPulseState`（energy/bass/mid/treble 快攻慢放：attack τ=0.02 s / release τ=0.22 s；onset τ=0.12 s 且先衰减后触发；beatPulse τ=0.20 s；`ripples` 仅由 beat 驱动：寿命 `0.30+0.18×strength`（0.30–0.48 s）、`MAX_RIPPLES=4`、band 取该拍最新 onset 主频带近似，seek/reset 只对齐不补发）、`CoverRhythm`（起始 1.03 → `1.12+0.08×strength`、三次方 ease-out、alpha `(1−phase)^1.15×(0.34+0.34×strength)≤0.7`、描边 `2.6dp×(0.8+0.45×strength)`、primary/tertiary 低透明配色）、`PlayerScreen` 封面 `scale=breathScale×(1+0.025·energy+0.06·beatPulse+0.015·onset)×(1+0.12·charge+0.06·punch)`、`PlayerControls` 大跳转按钮 `breathScale×(1+0.018·energy+0.04·beatPulse+0.012·onset)`；记录见 `docs/ASMusic-M3-Expressive-Redesign.md` 第 99 节。 |
| 5 | 离线预分析（Essentia BPM/grid） | ✅ 已完成（代码提交 `8f32b28`，详见 Redesign 第 100 节） | 按计划执行：Essentia `v2.1_beta5` `RhythmExtractor2013 (multifeature)` 最小裁剪 27 个算法交叉编译为 arm64-v8a `libessentia_rhythm.so`（1,381,536 B，AGPLv3，JNI 源码/CMake/重编说明见 `androidApp/src/main/cpp/essentia-rhythm/`）；`RhythmPcmDecoder` 解码本地/已下载/缓存导出音频为 44.1 kHz 单声道（上限 8 分钟），`OfflineRhythmAnalyzer` 解析 BPM/拍点并把 confidence `[0,5.32]` 归一化到 `[0,1]`，`RhythmGridStore` 以 `filesDir/rhythm_grids/<sha256>.json` 缓存（400 文件/30 天），`RhythmGridManager` 后台队列取消旧任务并复用磁盘/内存结果；`LegacyMusicAdapter` 播放时离线网格优先、无网格或无效时回退实时节拍钟。手机 PLK110 真机验证本地 WAV 分析 3.9–4.8 s/4 分钟曲（约 49–68 倍实时）、缓存命中 0 ms、离线拍点连续且暂停/seek/切歌正常、在线流回退实时；`PlaybackCache` 导出路径与平板未单独实测。 |

- 验收状态：批次 1～4 真机走查在平板 `5acc91d4`（25091RP04C，Android 17）完成（批次 1：两首在线流行曲波纹稳定出现、暂停静止、恢复播放与切歌正常、无崩溃；批次 2：按 `currentPosition` 取帧误差 ≤ 5.65 ms、消除约 463 ms 超前；批次 3：101.73 BPM 与 120.08 BPM 两曲稳定锁拍、拍间隔标准差 5.50 / 5.63 ms、暂停恢复与 seek 重锚正常；批次 4：强拍曲《千金胧梦》约 147.9–149.9 BPM 稳定出拍，封面单条短环与拍点脉冲可见，暂停两帧封面区像素差 0、歌词页全高停靠无封面动效、长按 seek 后 epoch 重锚并重锁 148.1 BPM，弱曲《ロスタイム》未锁拍时仅轻微呼吸无短环）；手机 `3B15AV00WL600000`（PLK110）当次未接入 adb，手机形态与纯器乐/氛围曲、120 BPM 点击轨走查待补；批次 4 的系统「减少动态」开关实切与高精度相位录屏量化也待补。逐批验证记录、截图归档与已知限制以 `docs/ASMusic-M3-Expressive-Redesign.md` 对应小节为准。批次 5 真机走查在手机 `3B15AV00WL600000`（PLK110，Android 17）完成：本地 WAV 离线分析/缓存复用/暂停恢复/长按 seek 重锚/切歌自动分析均通过，在线流回退实时正常，`confidence` 归一化后 strength 为 0.72–1.0（不再恒定 1.0）；`PlaybackCache` 未下载缓存曲目导出路径与平板形态未单独实测。

<p align="center">
  <img src="assets/readme/app-icon.png" alt="Explayer 应用图标" width="180">
</p>

# Explayer

基于 **Material 3 Expressive** 的 Android 音乐播放器。项目由 ASMusic Expressive 更名而来，当前正式版本 `1.5.0`（versionCode 119，应用 ID `com.explayer.app`，minSdk 24，仅 arm64-v8a）；包含本地音乐目录浏览、内嵌标签读取与 Lyrico 外部标签编辑、多源逐字歌词、播放页音频规格标签与 Signal Path、评论列表、底栏落体过渡与沉浸式动态流光歌词；升级频域起音 + 时间轴对齐 + 因果节拍钟 + Essentia 离线节拍预分析的音频律动系统；手机与平板使用相互独立的前端壳层与布局，平板适配宽屏 NavigationRail、侧栏播放 / 歌词与悬浮大圆角播放器，并支持 Material Shapes 与全局普通形状模式；已移除歌曲分享功能、普通歌词逐字高亮与沉浸歌词静态封面背景。

> 下载正式版：[Releases · lwhhz/Explayer](https://github.com/lwhhz/Explayer/releases/latest)

## 特性

- 全面的 Material 3 Expressive 界面：动态取色、封面配色、MaterialShapes 形状与官方形变动效；支持全局普通形状模式（圆角矩形 / 圆形）与 Material Shapes 模式切换，禁用斜切形状，首页我的页、音乐库与统计页容器统一圆角矩形
- 音频律动升级：频域起音与 AGC 归一化、按播放位置取帧的时间轴对齐、自相关测速 + PLL 因果节拍钟、节拍脉冲与快攻慢放包络、封面临场短环；本地、下载与已缓存歌曲后台预分析 Essentia BPM / 拍点网格，离线网格优先并在失效时回退实时节拍钟
- 播放页：支持圆角矩形封面形状与 Material Shapes 形变过渡切换，普通形状模式自动隐藏形状入口并适配圆形控件与播放控制布局；动效设置可单独关闭「播放页律动视觉效果」只保留封面呼吸；播放队列同步歌单拖动排序修复
- 独立平板宽屏前端：NavigationRail、侧栏播放页与歌词、无背景悬浮全宽大圆角迷你播放器及弹性显隐；手机端独立壳层并锁定竖屏，互不影响
- 首页、发现、播放页、歌词、歌单、歌手/专辑、本地与下载管理等完整音乐体验
- 网易云音乐账号与接口、多平台歌曲来源、逐字歌词、音频缓存与音源脚本
- QQ / 酷狗歌曲播放与下载仅由第三方 JS 音源解析音频，不向官方接口请求音频流
- 首页新碟上架、排行榜、热门推荐直达「查看全部」分页
- 顶部物理挂件与心动模式下滑页面、可自定义的 Hero 条与只读个人歌单模块
- 我的歌单自定义封面 MaterialShape（本地歌单与个人在线歌单，支持跟随歌单 / 8 种固定形状）
- 设置页「关于」展示透明底应用徽章与软件信息；「我的」页设置入口下方提供独立更新控件，支持检查更新、发现更新后流星微光提示、查看当前 / 新版本更新日志、下载进度内嵌与安装（每次下载前清理历史安装包与未完成临时文件）
- 本地歌曲自动读取音频内嵌封面，并在缺少内嵌封面时回退在线匹配（由 PR #1 贡献）
- 本地歌曲扫描校验 MediaStore 记录可用性，外部删除后刷新不再残留；支持多存储卷、非音乐标记音频兜底、文件名元数据补全与损坏文件过滤
- 本地音乐按存储卷与有歌目录逐级浏览：只显示通往歌曲的目录路径，支持面包屑返回、递归歌曲数与当前目录/子树播放
- 本地歌单菜单支持「按曲目号排序」：读取本地音频文件内嵌标签的曲目号，有编号的歌曲升序排列，无标签曲目号的歌曲保持原相对顺序排在后面
- 物理挂件随播放器展开/收起过渡显示并渐隐渐显；已下载列表展示进行中任务的封面、歌名、进度条、网速与百分比
- 下载歌曲按所选音质保存实际规格与内嵌标签，本地与下载入口显示一致；歌词与逐字歌词随下载持久保存
- 心动模式开启 / 退出提示，退出后以最后播过的喜欢歌曲为起点继续播放「我喜欢的音乐」
- 歌手页「收藏歌单」：一键把歌手页歌曲收录为同名个人在线歌单；个人在线歌单支持删除并同步网易云、短时间可撤销
- 设置页与「我的」页、账号与登录、音源脚本、诊断与修复、评论区统一采用渐进式披露与 Expressive 分段圆角列表；音源脚本导入后默认启用；设置页折叠摘要精简为单行
- 设置页音质选项对齐网易云：标准 / 极高 / 无损 / Hi-Res；在线播放选择 Hi-Res 但歌曲无该音质时正确回退无损；网易云 VIP 标签与真实 Hi-Res 取流
- 物理挂件绳索加长，静止位置略低于右上角顶部控件高度

## 特色展示

| 播放页封面形状切换 | 播放页组件 | 收藏交互 |
| :---: | :---: | :---: |
| <img src="assets/readme/player-cover-shape-demo.gif" alt="播放页封面形状切换演示" width="220"> | <img src="assets/readme/player-components-demo.gif" alt="播放页组件演示" width="220"> | <img src="assets/readme/collection-demo.gif" alt="收藏演示" width="220"> |
| 封面在多种 MaterialShape 轮廓间切换，并联动封面配色 | Material 3 Expressive 播放控件与异形组件 | 收藏按钮与心形动效交互 |

## 模块结构

| 模块 | 内容 |
|---|---|
| `:expressive-ui` | 纯 Material 3 Expressive Compose UI（页面、主题、动效、MaterialShapes、组件），不依赖 classic UI / Haze / backdrop |
| `:androidApp` | 应用入口 `ExpressiveActivity`、播放服务与音源/缓存/歌词运行引擎、AMLL 歌词资源与 Node 原生库 |
| `:app` | 与 UI 解耦的领域模型、播放队列/缓存/音源策略与 Android 端歌词解析实现 |

已移除 classic 液态玻璃 UI、`MainActivity`、`backdrop` / `haze` 依赖与 `baselineprofile` 模块。

## 构建

需要 JDK 21 与 Android SDK（compileSdk 37 / build-tools 37.0.0）。用环境变量指定 SDK，或在仓库根创建本地 `local.properties`（已被 `.gitignore` 忽略）：

```properties
sdk.dir=/path/to/Android/Sdk
```

```bash
./gradlew :androidApp:assembleExpressiveDebug
./gradlew :androidApp:assembleRelease
./gradlew :expressive-ui:testDebugUnitTest :androidApp:testDebugUnitTest
```

Release 签名：将 keystore 放到 `keys/appstore-release.jks`（已被 `.gitignore` 忽略），并在 `local.properties` 或环境变量中提供：

```properties
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=appstore
RELEASE_KEY_PASSWORD=...
```

未提供 keystore 时产出未签名包；正式发布包使用上述 release 签名。

## 说明

- 更名后应用 ID 变为 `com.explayer.app`，与旧的 `com.asmusic.app.expressive` 为两个独立应用，数据空间不互通。
- 登录 cookie/token、本地 `local.properties`、签名 keystore 与 `token.txt` 均不在仓库内。
- 详细 Material 3 Expressive 重做记录见 `docs/ASMusic-M3-Expressive-Redesign.md`。
- 本项目不是网易云音乐官方客户端，仅用于个人学习与界面/播放链路研究。
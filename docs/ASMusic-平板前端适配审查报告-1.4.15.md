# Explayer 平板前端适配审查报告（1.4.15 / versionCode 115）

- 审查日期：2026-12-28
- 真机：Xiaomi 25091RP04C（Android 17 / API 37，adb 序列号 `5acc91d4`）
- 屏幕：3392×2400 @440dpi（density 2.75），横屏窗口 `w1233dp × h873dp`（sw873dp），竖屏 `w873dp × h1233dp`；系统字号 1.0
- 应用：Explayer 1.4.15（包名 `com.explayer.app`），网易云已登录；播放、心动模式、队列、评论等均为真实数据
- 方法：adb 真机逐页截图 + `uiautomator dump` 坐标核对 + 源码比对（文件:行号）。截图见 `docs/screenshots/tablet-1.4.15/`
- 结论：平板只完成了「壳层（Rail + 右侧 420dp 常驻面板）+ 网格列数 + 详情双栏 + 弹层限宽」四类适配；**页面内部仍全部按手机单列宽度书写**，且宽屏壳层分支没有接上 1.4.13 / 1.4.15 在手机端补的过渡动效。下面按 P0 / P1 / P2 分级列出。

---

## P0：明显破版 / 手机端效果在平板不生效

### P0-1 侧栏播放页沿用手机竖排布局，巨型切歌 shape 被面板左右边缘裁切、挤压歌名区
- 现象（`07-player-side-panel.jpg` / `07-player-side-panel-crop.jpg`）：420dp 侧栏里，上一首 / 下一首的大 shape 按钮按 `maxWidth * 0.42` 算出约 176dp，左右各被面板边缘截掉 1/3（隐藏偏移是给全屏手机边缘设计的），中间标题区被压到约 153dp 宽；「正在播放 / Explayer」标题与右上两个按钮叠在封面波纹装饰线上；整个播放页像一张被裁过的手机截图。
- 根因：
  - `PlayerScreen.kt:539` `val wide = maxWidth >= 720.dp`；壳层始终用 420dp 侧栏承载播放页（`ExpressiveApp.kt:385-390、488`），所以 **`PlayerScreen` 里为宽屏准备的「封面/控制双栏」分支（`PlayerScreen.kt:540-617`）在平板上永远走不到（死代码）**，永远落入手机竖排分支（`PlayerScreen.kt:618-708`）。
  - `PlayerScreen.kt:642` `stageHeight = (maxWidth * 0.42f).coerceIn(124.dp, 196.dp)`；`PlayerControls.kt:194-240` `shapeSize = maxWidth * 0.42f`、`lanePadding = visibleWidth + 16.dp` → 420dp 下 shape 176dp、中间 lane 仅 153dp，两个 shape 的 `offset(x = ±hiddenOffset)` 超出面板原点被裁。

### P0-2 侧栏内打开歌词：沉浸歌词把整机状态栏隐藏，左侧整页跳上去 90px；普通歌词与播放页出现双重安全区 inset
- 现象：
  - 在侧栏点「查看完整歌词」后，系统状态栏消失，**左侧设置页、Rail 和内容整体上移 90px（约 33dp）**（UI 树：「设置」标题 y 从 133 变为 43），退出歌词后跳回。见 `08-lyrics-side-panel.jpg`。
  - 普通歌词（`09`/`10`）：420dp 宽里大字号歌词贴边换行，「歌词」标题与歌词行、底部「0:17 / 4:28」时间行与歌词行直接叠字；顶部按钮（退出 / 普通-沉浸切换 / 队列）与顶栏文字重叠。
- 根因：
  - `components/AmllImmersiveLyrics.kt:147-160`：一旦组合就 `controller.hide(WindowInsetsCompat.Type.statusBars())`。手机端歌词是整页全屏，这么做没问题；平板端歌词只是 420dp 侧栏内容，却把整个应用窗口的状态栏一起隐藏，导致窗口 insets 变 0、全页面重排上移。
  - `screens/LyricsOverlay.kt:304` `NormalLyricsLayout` 内层再次 `expressiveSafeDrawingPadding()`，而壳层宽屏分支已经在外层加了 `.expressiveSafeDrawingPadding()`（`ExpressiveApp.kt:419`）→ 侧栏内出现双重 top/bottom inset（实测侧栏顶栏按钮顶边 74.5dp ≈ 33dp×2 + 8dp）。
  - `screens/PlayerScreen.kt:538` 同样在侧栏内又套了一层 `expressiveSafeDrawingPadding()`（同上双重 inset）。

### P0-3 打开/关闭侧栏播放页或队列：主内容瞬时被压窄重排；侧栏从下方滑入
- 现象：在歌单详情（或设置页）点迷你播放条 / 队列，**主内容宽度立刻从 1128dp 跳到 708dp 并重排**（详情封面 605px→451px，即 220dp→164dp，简介折两行；设置页开关 x 从 3161 跳到 2006），这一下没有过渡；右侧面板自己却用 `slideInVertically(tween(320))` 从屏幕底部滑上来（右侧常驻面板用底部滑入方向不对）。关闭时方向相反：先底滑退场，主内容最后一下跳回全宽（`22-queue-side-panel.jpg`、`23-shape-picker.jpg` 可与 `19` 前后的详情页对照）。
- 根因：`ExpressiveApp.kt:467-490` 的 `AnimatedVisibility` 只做 `slideInVertically/slideOutVertically + fadeIn/fadeOut`，且面板是 `Row` 的兄弟节点（不是覆盖层），`AnimatedVisibility` 进入时一帧就占走 `panelWidth` 宽，`Column(weight(1f))` 立即变窄。

### P0-4 心动模式页（宽屏）选中 Hero 卡片宽度失控，整页被拉成 1035dp 空卡片
- 现象（`11-heart-page.jpg`、`18-hero-playlist.jpg`）：选中的「心动模式」hero 卡实测 `[286,310]-[3150,618]` = 1041dp 宽、112dp 高，图标 48dp + 两行 25dp 文字挤在左侧，右侧约 800dp 全空；「开启心动」按钮 ≈ 1035dp 满宽；封面 108dp 居中，四周巨量留白。
- 根因：`HeartModePage.kt:224-227` `hasFollowingSmallItem = heroes.size > 1 || onAdd != null`，心动页始终传入 `onAdd`，所以恒为 true → `largeWidth = availableWidth - spacing - 56dp`；`QuickHeroMaxLargeWidth = 360.dp`（`:164`）只在没有后续小卡时才生效。`HeartModePage.kt:114-116` `HeartVinylCoverSize = 108.dp` 固定；`:1150-1152` `Button(fillMaxWidth())`。
- 连带：自定义模块（歌单 hero，`18-hero-playlist.jpg`）里「播放全部」约 800dp 宽 + 右侧小「随机播放」，下面曲目行标题 x=545、时长 x=3215，横跨 1030dp 对拉到两端。

### P0-5 手机端 1.4.13「底栏落体过渡」与 1.4.15「挂件转场渐隐渐显」在平板上不生效
- 现象：
  - 从「今天」进入设置 / 详情 / 统计等二级页时，左侧 NavigationRail 原地不动，没有任何过渡（手机端底部导航 + 迷你条会下落、切回时弹簧回弹）。
  - 在首页打开侧栏播放页（或队列）的瞬间，心形挂件**直接消失**；关闭面板时**直接出现**，没有 220ms 渐隐/渐显（手机端 `heart-pendant-alpha` 动画）。
- 根因：
  - `ExpressiveApp.kt:285-300` 的 `dockVisibility` 动画只作用在手机分支（`:514-526` offset、`:528-539` 传 `dockVisibilityReader`）；宽屏分支 `AppNavigationRail` 在 `:421-424` 直接常驻，没有接入任何 dock/route 动画。
  - `design/PlayerOverlayTransition.kt:47-56` 宽屏返回 `composed = visible, visible = visible`（注释写着「Wide side-panel layout keeps its existing top-level behavior」）；`ExpressiveApp.kt:445-457` 宽屏是 `else if (widePendantLayer.visible) HeartPendantOverlay(...)` 直切，没有手机分支 `:598-640` 的 `animateFloatAsState(pendantAlpha)`。

---

## P1：排版 / 布局 / 显示大小

### P1-1 宽屏迷你播放条通栏 1128dp × 80dp，中间大片死区
- 现象（`05`/`14`/`15`/`16` 底部）：条体占满内容区宽（1128dp），高仍 80dp；左侧封面 46dp + 标题块（`widthIn(max = 220.dp)`），中间大段空白，歌词右对齐紧贴三颗控制键；右侧控制组仅 48dp 按钮。整体像被水平拉长的手机底栏。
- 根因：`ExpressiveApp.kt:459-465` 宽屏 `MiniPlayerBar(modifier = Modifier.padding(12.dp, 6.dp))` 无最大宽度；`:1175-1239` `wideBar` 分支只放了 `widthIn(max=220)` 标题与右对齐歌词。

### P1-2 首页「每日精选」Hero：卡片 1100dp 满宽，封面扇形仍限 300dp、按钮 936dp 宽
- 现象（`01-home.jpg`）：卡片 `[286..3298]`≈1100dp 宽、334dp 高；扇形封面区最大 300dp（`HomeScreen.kt:506、544-551` `coverMaxWidth = 300.dp`、`FannedCoverDeck` `scale = (maxWidth/290).coerceIn(0.82f, 1f)` 永远 ≤1），标题左对齐、封面居中、下方「播放 32 首」从 16dp 一直拉到约 936dp，右边再跟一个 48dp 圆形随机键——左右空、中间挤。
- 根因：`HomeScreen.kt:495-598` `HeroCard` 只有单列竖排：`BoxWithConstraints` 里只判断了 `stackActions`，没有任何宽屏两栏 / 最大宽度限制。

### P1-3 全宽单列列表：搜索、最近、下载、本地、歌单详情曲目行
- 现象（真机 UI 树坐标）：《每日精选》详情行：封面/序号 x≈1265-1518，歌名 x=1535，时长 x=3113-3205，三点 x=3241-3302 —— 歌名与时长之间空出约 490dp；搜索结果页搜索框拉满 1100dp，结果行同样两端对拉。行高、字号仍是手机规格。
- 根因：`Components.kt` 的 `TrackRow` / 搜索页列表 / `DetailScreens.kt` 右栏曲目列表都是 `fillMaxWidth()` 单行布局，未设最大宽度、未在宽屏拆分（如两列或右侧限宽 640dp）。

### P1-4 设置 / 账号 / 脚本 / 自检 / 统计：卡片满宽 1100dp，行长过大、信息密度低
- 现象：`06-settings.jpg`（开关在 x=3161 最右，一行文字横跨 1100dp）、`15-scripts.jpg`（表单控件、输入框、按钮全部 1100dp 宽）、`16-portrait-selfcheck.jpg`（每张自检卡 1100dp × ~90dp，一行只有标题+值），`14-stats.jpg`（4 张统计卡各 540dp 宽 2×2，「收听时段」图 1100dp 宽而 24 根柱只占中间约 1/3 区域，细柱贴在一起）。
- 根因：这些页面全部是 `fillMaxWidth()` 单列 + 手机字号；仅「分段控件 / 喜欢卡」有 `widthIn(max = 640.dp)` 限宽（`Components.kt:242`、`LibrarySections.kt:292`、`:336`），其余卡片未限宽，统计页柱图按全宽等分 24 份。

### P1-5 宽屏内容底部多出 116dp 空白
- 现象：宽屏下迷你条是 `Column` 兄弟节点（`ExpressiveApp.kt:425-466`），并不覆盖内容；但页面仍按 `bottom = 116.dp + LocalBottomOverlayInset.current` 留底（`HomeScreen.kt:120`、`LibraryScreen.kt:91` 等），而宽屏分支从未给 `AppContent` 传 `bottomOverlayInset`（`ExpressiveApp.kt:427-433`，默认 0）→ 最后一行下面恒多出约 116dp 空白（`01-home.jpg` 里「热门推荐」下方到迷你条的留白、`05`/`16` 同样可见）。
- 根因：`ExpressiveApp.kt:427-433` 宽屏调用 `AppContent` 时未传 `bottomOverlayInset = 0` 的对应减量（手机分支 `:503-511` 会传 `bottomOverlayInset`）。

### P1-6 竖屏平板：80dp Rail + 固定 420dp 面板吃掉一半宽度
- 现象（`16-portrait-selfcheck.jpg`）：竖屏 `w873dp` 仍走宽屏壳层；Rail 80dp 常驻，打开播放 / 队列后 420dp 面板占 48% 宽度，主内容只剩约 370dp，比手机还窄。横屏 1233dp 下面板也固定 420dp（占 34%）。
- 根因：`ExpressiveApp.kt:384-390` `wide = maxWidth >= 600.dp`、`panelWidth = if (maxWidth >= 840.dp) 420.dp else (maxWidth*0.42f).coerceAtLeast(280.dp)` —— 只按「是否 ≥840dp」粗分档，没有用窗口尺寸等级 / 窗口高度（竖屏 1233dp 高）与比例配合。

### P1-7 音乐库 / 发现页的宽屏网格
- 现象：5 列网格每张封面约 190-200dp（`02-discover.jpg`、`03-library.jpg`），列宽本身合理；但「我喜欢的音乐」卡 640dp 上限后右侧 470dp 空出（与下方 5 列网格左对齐、右侧断头）；歌单网格第一行 5 张已把整行占满、与上方 640dp 卡的右缘不对齐。属于视觉对齐问题，非破版。
- 根因：`LibrarySections.kt:286-331` 喜欢卡 `widthIn(max = 640.dp)` 与下方 `playlistGrid`（`LibrarySections.kt:257-283`，`fillMaxWidth` 等分 `columns`）未共享栅格。

### P1-8 字号 / 控件尺寸仍为手机规格，在 12 英寸级大屏上偏小
- 现象：Rail 图标 24dp / 标签 labelMedium 12sp（`ExpressiveApp.kt:826-849`），正文 14sp、标题 32sp 放在 1100dp 内容宽里比例明显偏小；迷你条高 80dp、各图标按钮 40-48dp 与手机完全一致；标题到正文的层级在宽屏上看不出大屏放大。触控目标合格，但视觉“显示大小”失衡。

### P1-9 宽屏迷你播放器底部两角仍是 12dp「内收」，下方已无底栏却没改成四角统一大圆角
- 现象（`01-home.jpg`、`05-profile-scrolled.jpg`、`14-stats.jpg` 底部）：迷你播放器上两角 28dp、下两角只有 12dp 的“倒扣 dock”外形。手机端这样是对的——它下方紧贴悬浮底部导航（`floatingNavigationBarShape` 上 12dp / 下 28dp），两者拼成一组圆角；但平板宽屏没有底部导航栏，播放器下面就是窗口底边 / 手势区，保留下内收的 12dp 小圆角显得突兀，也和其他大圆角容器不统一。
- 根因：`ExpressiveApp.kt:938` `barShape = remember(dockVisibility) { ExpressiveShapes.playerBarShape(dockVisibility) }`；`ExpressiveShapes.kt:192-200、302-328` `DockAwarePlayerBarShape` 在 `dockVisibility = 1` 时底角 12dp、`0` 时四角 28dp；宽屏分支调用 `MiniPlayerBar`（`ExpressiveApp.kt:460-464`）不传 `dockVisibility`，走默认 `{ 1f }`（`:869`），所以永远停在「下方有底栏」的 12dp 底角状态。
- 修复方向：宽屏分支给 `MiniPlayerBar` 传 `dockVisibility = { 0f }`（或直接用四角 28dp 的 `ExpressiveShapes.playerBarShape`），让平板底部播放器统一成大圆角；并把圆角形状纳入宽屏回归用例。

### P1-10 首页三个分区只展示 4 张封面，平板 5 列网格空出 1 列
- 现象（`01-home.jpg`）：热门推荐、新碟上架、排行榜三个分区各自只有 4 张卡——手机 2 列 × 2 行刚好铺满，平板上 5 列网格一行 4 张 + 第 5 列空白（「热门推荐」4 张后右侧空着一整列），三个分区的专辑/歌单封面数量明显偏少。数据源本身有足够条目：hotPlaylists 10 条、newAlbums 10 条、charts 6 条（`LegacyMusicAdapter.kt:1226-1243`）。
- 根因：`HomeScreen.kt:315-322` `HOME_SECTION_PREVIEW_LIMIT = 4` 写死上限，`homeHotPreview() / homeAlbumPreview() / homeChartPreview()` 都 `.take(4)`，没有跟随 `gridColumns`（`responsiveGridColumns`，`Theme.kt:296-302`；1233dp → 5 列）或宽屏档位变化。
- 修复方向：预览条数按列数 / 窗口尺寸档位计算，平板铺满 2 行（`columns * 2`，5 列 → 10 条，数据不足按实际），至少保证 `max(4, columns)` 补齐整行；同步调整 `CatalogPagesRobolectricTest` 中 `assertEquals(4, today.homeHotPreview().size)` 的旧断言。

---

## P2：细节 / 待确认

1. **P2-1 队列面板 420dp 一行 4 个操作**（上移 / 下移 / ≡ 拖拽 / ⋮）：歌名被截断（「Starting Fro…」「Man of the …」「Goodmorning P…」，`12-queue-side-panel.jpg`），上下箭头竖排挤在一起。
2. **P2-2 心动模式页在宽屏不覆盖左侧 Rail 和迷你条**（`11-heart-page.jpg`）：页面只盖内容区，Rail 仍高亮「今天」且可点（点它触发 `LaunchedEffect(state.tab, activeRoute)` 关闭心动页，`ExpressiveApp.kt:330-332`）；页底与迷你条之间露出首页一条缝（14dp + 6dp padding）。手机整页覆盖，需确认宽屏是否就以“内容区卡片”的形式为准。
3. **P2-3 挂件锚点在平板顶部栏的中间**（`01-home.jpg` x≈72% 屏宽处，距右侧搜索 / 刷新 300dp+）：`HeartPendant.kt` 锚点按 `widthDp * 0.75 - 50` 计算，是按手机「页面中线与右控件之间」推的，宽屏下与右侧控件组脱节，看起来像悬在标题栏空白处。
4. **P2-4 顶部胶囊 / 关闭按钮在心动页内容区两端**（相距 ~1000dp），页面顶部「拖动条」居中 —— 与手机端紧凑的顶部 chrome 观感不同。
5. **P2-5 发现页分类 chip 行**一屏露出 12.5 个，末尾半截（本身是横滑 `LazyRow`，非问题，仅记录）。
6. **P2-6 宽屏 Snackbar** `baseSnackbarPadding = 96.dp`（`ExpressiveApp.kt:395-402`），实测位置在迷你条上方正常（`18-hero-playlist.jpg`）。

---

## 已核对、未发现问题的部分（供对照）

- 详情页双栏（`>=600dp`）：左栏封面 220dp + 标题/副标题/简介 + 「播放全部」主按钮与「随机 / 下载」次按钮行，右栏曲目列表，横屏正常。
- 播放页封面 shape 选择 sheet、下载音质弹窗、评论面板、心动页添加模块 / 管理模块弹窗：`ModalBottomSheet` 自动限宽 640dp 居中，卡片排版正常（`13-shape-picker.jpg`、`19-download-quality.jpg`、`17-hero-add-sheet.jpg`）。
- 分段控件、喜欢卡片 640dp 限宽生效（实测 593dp/640dp 档）。
- 竖屏 873×1233dp 壳层不破版（与横屏同构）。
- 心动模式页的挂件拖拽打开、预览、收起、自由落体回弹；预测性返回缩放；主题/封面配色；均正常。

---

## 根因归纳与修复建议（供确认后分批执行）

1. **壳层动效与宽度过渡（对应 P0-2/3/5）**：宽屏分支接入与手机一致的三件事——`dockVisibility` 等价的导航过渡（Rail 可做宽度/透明度或跟随 content 的过渡）；挂件显隐改为与手机相同的 `animateFloatAsState`；侧栏面板改成 overlay 绘制（不参与 Row 宽度分配，或用 `AnimatedContent`/`animateDpAsState` 同步内容宽度），入场方向改 `slideInHorizontally`。
2. **侧栏播放页（P0-1）**：面板宽度不要固定 420dp（`>=840dp` 时至少 480dp 或按 `maxWidth*0.42` 取整）；`PlayerScreen` 的 `wide` 判断改按“是否作为侧栏”或 520dp 阈值决定紧凑版 stage（`shapeSize` 上限降到 ~128dp、不贴面板边裁切）；或直接用现有的 `PlayerScreen` 双栏分支呈现，使 `PlayerScreen.kt:540-617` 不再是死代码。
3. **歌词（P0-2）**：侧栏歌词不要再触发 `AmllImmersiveLyrics` 的全局状态栏隐藏（或只有整页全屏播放页才允许 hide status bar）；去掉 `LyricsOverlay.kt:304` / `PlayerScreen.kt:538` 在侧栏内的第二层 `expressiveSafeDrawingPadding()`；侧栏歌词的字号与顶/底渐隐遮罩按面板宽度重算。
4. **宽屏内容栅格与形状（P0-4、P1-1~P1-5、P1-9~P1-10）**：给 `HeartModePage` 内容加 `widthIn(max = 640.dp)` 居中容器、`QuickHeroMaxLargeWidth` 恒生效；给首页 Hero、迷你条、列表与表单设置宽屏最大内容宽度或两栏布局；修掉宽屏 `bottomOverlayInset`；宽屏 `MiniPlayerBar` 改用四角统一 28dp 的大圆角（`dockVisibility = { 0f }`）；首页三个分区预览条数从固定 4 改为随 `gridColumns` 档位（平板铺满 2 行）。
5. **显示密度（P1-6~P1-8）**：按 `WindowSizeClass`（compact/medium/expanded）分档设定面板宽、字号（`headline/title` 离散放大）与组件的 dp 规格；竖屏平板单独一档（不使用 420dp）。

> 备注：本次只做了真机走查与源码核对，未改任何源码；走查过程中临时添加的「日语流行」自定义模块已在真机撤销，恢复原状。

---

## 修复记录（2026-12-28，待真机验收）

> 说明：第一轮记录中已被后续真机反馈推翻的方案（侧栏紧凑播放页、队列隐藏上下箭头、全屏心动页、迷你条 720dp 限宽、平板全局隐藏挂件歌名图标等）以第二~五轮记录为准。

### 架构：手机 / 平板前端分离
- 新增 `design/DeviceLayout.kt`（`AppDeviceClass`、`LocalAppDeviceClass`，`smallestScreenWidthDp >= 600` 判为 Tablet）。
- `ExpressiveApp` 壳层拆为 `shell/PhoneAppShell.kt`（手机悬浮底栏 + 全屏播放 sheet + 挂件，行为冻结）与 `shell/TabletAppShell.kt`（Rail + 侧栏面板 + 停靠迷你条）。
- `ExpressiveActivity.onCreate` 对手机（sw < 600）锁定竖屏，平板保持可旋转。

### P0
- P0-1 侧栏播放页：`PlayerScreen` 增加 `dockSidePanel` 紧凑竖排分支，`PlayerStage(docked = true)` 96dp 紧凑控件不被面板裁切。
- P0-2 侧栏歌词：`AmllImmersiveLyrics(hideSystemStatusBar)` 侧栏不隐藏全局状态栏；去掉 `LyricsOverlay` / `PlayerScreen` 侧栏内二次 `expressiveSafeDrawingPadding()`；侧栏歌词字号与顶/底留白重算。
- P0-3 面板过渡：`WidePlayerPanelSlot` 宽度 320ms tween 动画 + clip 右侧滑入，主内容平滑让位。
- P0-4 心动页：内容限宽 640dp 居中（背景仍铺满）；`QuickHeroMaxLargeWidth = 360dp` 恒生效；开启按钮 `widthIn(max = 420dp)`；平板封面 108 → 148dp。
- P0-5 过渡：宽屏 Rail 接入与手机同款阻尼弹簧收起 / 回弹；挂件显隐改 `animateFloatAsState` 220ms 渐显渐隐。

### P1
- P1-1 迷你条：`widthIn(max = 720dp)` 居中、`dockVisibility = { 0f }`。
- P1-2 首页 Hero：≥ 640dp 改左右两栏（文案 / 操作在左，扇形封面在右），按钮限宽。
- P1-3 / P1-4 列表与表单页：新增 `Modifier.wideCentered(maxWidth)`（手机不受影响），搜索 / 最近 / 下载 / 本地 / 详情曲目行 960dp 限宽居中，详情双栏 1040dp 限宽居中；设置 / 账号 / 脚本 / 自检 / 统计 / 关于 / 导入 840dp 限宽居中。
- P1-5 底部留白：`expressiveBottomContentPadding` 宽屏 24dp。
- P1-6 面板宽度：`(maxWidth * 0.42).coerceIn(340, 460)`，竖屏平板约 366dp。
- P1-7 音乐库：喜欢卡不再 640dp 截断，与歌单网格同宽。
- P1-8 显示密度：平板 Typography 分档放大（headline ×1.14~1.18、title ×1.10~1.12、body/label ×1.06~1.08）；Rail 宽 88dp、图标 28dp、标签 labelLarge；迷你条高 88dp、封面 52dp、控件 48 / 54dp。
- P1-9 圆角：见 P1-1（四角统一 28dp）。
- P1-10 首页分区：预览条数 `homePreviewLimitFor(columns) = max(4, columns × 2)`，5 列自动 10 条；手机仍 4 条。

### P2
- P2-1 队列：平板行内隐藏上下箭头（改为拖拽手柄的自定义无障碍操作），歌名空间增加；面板加宽至 460dp。
- P2-2 心动页改为覆盖整个窗口（含 Rail 与迷你条，手机同款整页接管）。
- P2-3 挂件锚点：平板固定在内容区右侧 150dp 处（靠近右上角控件组）。
- P2-4 心动页顶部胶囊 / 关闭按钮随 640dp 容器居中。
- P2-5 / P2-6 仅记录 / 已验证，无需改动。

### 验证
- `:expressive-ui:compileDebugKotlin`、`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest` 全部通过。
- `:androidApp:assembleRelease` 后通过 adb 安装到平板 `5acc91d4`，不做真机自动化测试。

### 第二轮真机反馈调整（2026-12-28）
- 底部播放器改为悬浮在页面之上（内容区 Box 内 `AnimatedVisibility` 叠加，不再占用独立容器槽），去掉周围/下方的不透明背景；页面通过 `LocalBottomOverlayInset = 100dp` 预留滚动空间。
- 迷你条显隐改用官方 `MaterialTheme.motionScheme`：`defaultSpatialSpec<IntOffset>()` 弹性滑入/滑出 + `defaultEffectsSpec<Float>()` 渐显渐隐；停止播放时保留最后一首数据完成退出动画（`trackOverride`），减少动效时降级为 snap。
- 每日精选 Hero 卡片右上角小箭头控件移除（整卡仍可点击进入歌单，语义保留「查看歌单」）。
- 平板心动页不再全屏：改为内容区右上角 420×560dp 小卡片（四角 32dp 圆角 + 原有重力下落/回弹/收回动画）；挂件预览同步缩到该卡片位置，挂件锚点移到卡片左侧（距卡片左缘 14dp）。P2-2 按此覆盖。
- 撤销 B2 的播放页布局改动：`PlayerControls.kt` 恢复原样（移除 `docked` 变体与 `PlayerCredits` 抽取），`PlayerScreen.kt` 恢复原 `expressiveSafeDrawingPadding()` 与手机竖排布局（移除侧栏专用分支）；仅保留侧栏沉浸歌词不隐藏状态栏（`hideSystemStatusBar = !sidePanel`）、侧栏歌词排版与队列行调整。
- 重新通过 `:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest`，构建 release 并安装到平板 `5acc91d4`。

### 第三轮真机反馈调整（2026-12-28）
- 播放队列：平板不再用整页侧栏 `QueuePanel` 替换播放页，改为与评论 / 封面形状等控件一致的 `ModalBottomSheet`；队列行恢复上下箭头（全宽弹层不再需要窄栏无障碍降级）。
- 快捷页位置：平板心动模式卡片与预览整体下移，顶部留白 76dp（`HeartTabletPageTopMargin`）避开首页右上角两个操作控件；右侧留出 64dp 挂件通道（`HeartTabletPageEndMargin`）。
- 物理挂件：平板锚点移到快捷页右侧 14dp 处，挂绳起点与卡片顶边对齐并随物理位置一致，不再位于快捷页左侧。
- 底部播放器：移除歌名左侧的播放中 shape 动画（`PlaybackShapeGlyph`）；平板迷你条取消 720dp 限宽，恢复内容区全宽（左右 16dp 边距），四角保持统一大圆角。
- 手势：移除底部播放器上拉打开播放页（平板 `wideDragUpModifier` 已删除，点击仍可打开）；移除播放页顶部栏下拉关闭（`dismissDragModifier` 已删除）。
- 播放页关闭：`AppController.back()` 不再关闭已展开的播放页；平板侧栏播放页消费系统返回手势但不关闭面板（仅播放页顶部收起箭头可关闭）；手机 sheet 行为保持不变。
- 新增 / 更新测试：`backDoesNotCloseExpandedPlayer`，以及平板队列底部弹层用例；`:expressive-ui:compileDebugKotlin`、`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest` 通过，release 已安装到平板 `5acc91d4`。

### 第四轮真机反馈修正（2026-12-28）
- 挂件位置：平板锚点改回靠近右上角操作控件左侧（内容区右缘内收 150dp），挂绳重新从页面顶边垂下。
- 快捷页位置：平板心动模式卡片与预览不再放在右上操作控件下方，改为靠近顶部（16dp）、右边缘停在右上角两个操作控件左侧的悬浮卡片（`HeartTabletPageEndMargin = 120dp`：两个 48dp 控件槽 + 16dp 页面边距 + 8dp 间距）；预览时挂绳不再跟随卡片移动。
- 播放页收起箭头：`PlayerTopBar` 左上角图标由向下箭头改为朝右的 `KeyboardArrowRight`。
- 系统返回：平板不再由播放页吞掉系统返回，`AppShell` 在平板侧栏播放页展开时继续响应系统返回（返回上一页 / 离开应用，均不关闭播放页）；播放页内队列、评论、封面形状、歌词等子页仍各自处理返回。手机全屏 sheet 行为保持不变。

### 第五轮：手机端隔离复核（2026-12-28）
逐文件审计工作树 diff，修正了以下会波及手机前端的共享改动，并保持平板侧已验收效果不变：
- **播放页收起箭头**：`PlayerControls.PlayerTopBar` 按 `LocalAppDeviceClass` 分流——平板保持朝右 `KeyboardArrowRight`，手机恢复原向下 `KeyboardArrowDown`。
- **迷你条歌名行**：`ExpressiveApp.MiniTrackTitleRow` 恢复 `playing` / `glyphColor` / `showGlyph` 与 `PlaybackShapeGlyph`；手机宽条恢复播放中图标、紧凑条保持 `showGlyph = false`；平板通过 `showGlyph = !tabletScale` 继续隐藏。
- **首页每日精选卡片**：`HomeScreen.HeroCard` 恢复手机原卡片（右上小箭头按钮 + 原点击语义），仅 Tablet 使用无箭头卡片 / ≥640dp 双栏布局；`DailyFeatureCard` 恢复 `onOpen` / `openEnabled` 传参，手机卡片视觉与交互回到 HEAD。
- **心动模式页**：`QuickHeroStrip` 大卡宽度 360dp 上限与 `HeartHeroActions` 按钮 420dp 上限仅在 Tablet 生效，手机恢复原宽度公式。
- **返回状态机**：`AppController.back()` 默认恢复原逻辑（返回关闭展开播放页）；仅平板在 `ExpressiveApp` 构造时传 `keepPlayerOpenOnBack = true`，使平板返回继续走页面栈 / 离开应用而不关闭侧栏播放页。`AppControllerTest` 拆成手机默认行为与平板模式两个用例。
- **壳层与布局**：`PhoneAppShell` 与 HEAD 原手机分支逐项核对一致；`wideCentered`、`expressiveBottomContentPadding`、`Theme` 字号缩放、`HeartPendant` 宽屏锚点、`LyricsOverlay` / `AmllImmersiveLyrics` 的 `sidePanel` 分支、`PlayerOverlayTransition` 宽屏分支均由设备类型或宽度阈值隔离，手机宽度下与 HEAD 等价；手机端唯一有意改动仍为 `ExpressiveActivity` 按 `smallestScreenWidthDp < 600` 锁定竖屏。
- 复核后通过 `:expressive-ui:compileDebugKotlin`、`:expressive-ui:ktlintCheck`、`:expressive-ui:testDebugUnitTest` 并重新构建 release 安装到当前手机 `e91fb0f`。
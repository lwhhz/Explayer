package com.asmusic.expressive.ui.screens

import android.os.SystemClock
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.components.AmllImmersiveLyrics
import com.asmusic.expressive.ui.components.AudioFormatTag
import com.asmusic.expressive.ui.components.CommentsSheet
import com.asmusic.expressive.ui.components.CoverArt
import com.asmusic.expressive.ui.components.EmptyBlock
import com.asmusic.expressive.ui.components.ErrorBlock
import com.asmusic.expressive.ui.components.ExpressivePlayButton
import com.asmusic.expressive.ui.components.LoadingBlock
import com.asmusic.expressive.ui.components.ShapedIconButton
import com.asmusic.expressive.ui.components.TRACK_ITEM_KEY_PREFIX
import com.asmusic.expressive.ui.components.TrackAudioInfoDialog
import com.asmusic.expressive.ui.components.TrackDragReorderState
import com.asmusic.expressive.ui.components.TrackRow
import com.asmusic.expressive.ui.components.rememberTrackDragReorderState
import com.asmusic.expressive.ui.design.AppSpacing
import com.asmusic.expressive.ui.design.ExpressiveShapes
import com.asmusic.expressive.ui.design.LocalPlainShapes
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.design.LyricsIndex
import com.asmusic.expressive.ui.design.MotionPolicy
import com.asmusic.expressive.ui.design.MusicPulseState
import com.asmusic.expressive.ui.design.PlayerCoverShapeOption
import com.asmusic.expressive.ui.design.PlayerSheetState
import com.asmusic.expressive.ui.design.ROUNDED_RECT_COVER_SCALE
import com.asmusic.expressive.ui.design.coverDerivedColorScheme
import com.asmusic.expressive.ui.design.expressiveSafeDrawingPadding
import com.asmusic.expressive.ui.design.rememberMorphingCoverShape
import com.asmusic.expressive.ui.design.rememberMorphingRandomChipPair
import com.asmusic.expressive.ui.design.rememberMusicPulse
import com.asmusic.expressive.ui.port.ArtistUi
import com.asmusic.expressive.ui.port.ArtworkPort
import com.asmusic.expressive.ui.port.CoverColorModeUi
import com.asmusic.expressive.ui.port.LyricLineUi
import com.asmusic.expressive.ui.port.LyricsUi
import com.asmusic.expressive.ui.port.PlaylistKindUi
import com.asmusic.expressive.ui.port.PlaylistUi
import com.asmusic.expressive.ui.port.TrackUi
import com.asmusic.expressive.ui.registry.LocalExpressiveRegistries
import com.asmusic.expressive.ui.registry.PlayerActionContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    controller: AppController,
    state: AppUiState,
    dockSidePanel: Boolean = false,
    sheet: PlayerSheetState? = null,
    sheetTravelPx: Float = 0f,
    onSurfaceColorChange: ((Color) -> Unit)? = null,
) {
    val track = state.player.current
    if (track == null) {
        LaunchedEffect(Unit) { controller.closePlayer() }
        return
    }
    val baseScheme = MaterialTheme.colorScheme
    val palette = rememberPalette(track.coverUrl, controller.ports.artwork)
    val playerCoverScheme =
        remember(baseScheme, palette, state.preferences.coverColorMode) {
            if (state.preferences.coverColorMode == CoverColorModeUi.PlayerOnly && palette.isNotEmpty()) {
                coverDerivedColorScheme(baseScheme, palette.map { it.toArgb() })
            } else {
                null
            }
        }
    // Hoisted above the cover-scheme branch so the shapes survive palette/theme switches and
    // morph on every track change through the official MaterialShapes transition.
    val (shapePickerButtonShape, addToPlaylistButtonShape) =
        rememberMorphingRandomChipPair(track.key, LocalReduceMotion.current)
    if (playerCoverScheme != null) {
        MaterialTheme(
            colorScheme = playerCoverScheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
        ) {
            PlayerScreenContent(
                controller = controller,
                state = state,
                dockSidePanel = dockSidePanel,
                sheet = sheet,
                sheetTravelPx = sheetTravelPx,
                onSurfaceColorChange = onSurfaceColorChange,
                shapePickerButtonShape = shapePickerButtonShape,
                addToPlaylistButtonShape = addToPlaylistButtonShape,
            )
        }
    } else {
        PlayerScreenContent(
            controller = controller,
            state = state,
            dockSidePanel = dockSidePanel,
            sheet = sheet,
            sheetTravelPx = sheetTravelPx,
            onSurfaceColorChange = onSurfaceColorChange,
            shapePickerButtonShape = shapePickerButtonShape,
            addToPlaylistButtonShape = addToPlaylistButtonShape,
        )
    }
}

@Composable
private fun PlayerScreenContent(
    controller: AppController,
    state: AppUiState,
    dockSidePanel: Boolean,
    sheet: PlayerSheetState?,
    sheetTravelPx: Float,
    onSurfaceColorChange: ((Color) -> Unit)?,
    shapePickerButtonShape: Shape,
    addToPlaylistButtonShape: Shape,
) {
    val player = state.player
    val track = player.current
    if (track == null) {
        LaunchedEffect(Unit) { controller.closePlayer() }
        return
    }
    val prefs = state.preferences
    val plainShapes = LocalPlainShapes.current
    val showShapePicker = !plainShapes
    val coverShapeOption = PlayerCoverShapeOption.fromId(prefs.playerCoverShape)
    val surfaceColor = MaterialTheme.colorScheme.surface
    SideEffect { onSurfaceColorChange?.invoke(surfaceColor) }
    val lyricsLoad = rememberLoad("player-lyrics", track.key) { controller.ports.lyrics.lyrics(track) }
    val audioInfo by controller.ports.audioInfo.info
        .collectAsState()
    // Keep the lyrics sheet open when skipping from its own transport controls so the new track
    // loads in place and the previous/next shapes can morph.
    var lyricsOpen by remember { mutableStateOf(false) }
    var shapePickerOpen by remember(track.key) { mutableStateOf(false) }
    var commentsOpen by remember(track.key) { mutableStateOf(false) }
    var audioInfoOpen by remember { mutableStateOf(false) }
    var playbackQualityOpen by remember(track.key) { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    val overlayBlocksPlayerBack =
        lyricsOpen || state.queueExpanded || commentsOpen || (shapePickerOpen && showShapePicker) || playbackQualityOpen
    // Report the exit intention before the navigation state flips so top-level overlays can react
    // at the exact moment the collapse arrow is triggered.
    val requestPlayerCollapse: () -> Unit = {
        sheet?.markExitIntent()
        controller.closePlayer()
    }
    val platformId = track.platformId.ifBlank { "wy" }
    // 优先平台字符串 ID；旧数据缺字段时回退数字 ID；仍无有效 ID 时控件保持不可点击。
    val artistSourceId =
        track.artistSourceId.ifBlank {
            track.artistId
                .takeIf { it > 0L }
                ?.toString()
                .orEmpty()
        }
    val albumSourceId =
        track.albumSourceId.ifBlank {
            track.albumId
                .takeIf { it > 0L }
                ?.toString()
                .orEmpty()
        }
    val onOpenArtist: (() -> Unit)? =
        if (track.artist.isNotBlank() && !track.isLocal && artistSourceId.isNotBlank()) {
            {
                if (!dockSidePanel) controller.closePlayer()
                controller.push(
                    AppRoute.ArtistDetail(
                        ArtistUi(
                            id = track.artistId,
                            name = track.artist,
                            subtitle = track.platformLabel,
                            platformLabel = track.platformLabel,
                            stableKey = "artist:$platformId:${artistSourceId.ifBlank { track.artist }}",
                            platformId = platformId,
                            sourceId = artistSourceId,
                        ),
                    ),
                )
            }
        } else {
            null
        }
    val onOpenAlbum: (() -> Unit)? =
        if (track.album.isNotBlank() && !track.isLocal && albumSourceId.isNotBlank()) {
            {
                if (!dockSidePanel) controller.closePlayer()
                controller.push(
                    AppRoute.AlbumDetail(
                        PlaylistUi(
                            id = track.albumId,
                            title = track.album,
                            subtitle = track.artist,
                            coverUrl = track.coverUrl,
                            kind = PlaylistKindUi.Album,
                            stableKey = "album:$platformId:${albumSourceId.ifBlank { track.album }}",
                            platformId = platformId,
                            sourceId = albumSourceId,
                            sourceLabels = listOf(track.sourceLabel).filter { it.isNotBlank() },
                            platformLabel = track.platformLabel,
                        ),
                    ),
                )
            }
        } else {
            null
        }
    if (sheet != null) {
        PredictiveBackHandler(enabled = !overlayBlocksPlayerBack) { events ->
            try {
                events.collect { event ->
                    sheet.beginDrag()
                    if (event.progress > 0.001f) sheet.markExitIntent()
                    sheet.dragTo((1f - event.progress).coerceIn(0f, 1f))
                }
                val wasExpanded = state.playerExpanded
                controller.closePlayer()
                if (!wasExpanded) sheet.settle(0f, reduceMotion)
            } catch (cancel: CancellationException) {
                sheet.settle(if (state.playerExpanded) 1f else 0f, reduceMotion)
                throw cancel
            }
        }
    }

    val palette = rememberPalette(track.coverUrl, controller.ports.artwork)
    val duration = state.progress.durationMs.takeIf { it > 0L } ?: track.durationMs
    val position = state.progress.positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
    val highlight = palette.getOrNull(0) ?: MaterialTheme.colorScheme.primaryContainer
    // The lyrics sheet is opaque: stop cover breathing and audio-reactive ripples while it is open
    // instead of rendering a full extra Compose frame loop underneath the WebView.
    val artworkAnimationsActive = player.isPlaying && !lyricsOpen
    // One shared breath + rhythm clock keeps the cover, ripples and giant skip shapes in sync.
    val artworkBreathScale =
        if (MotionPolicy.useBreathingArtwork(artworkAnimationsActive, reduceMotion)) {
            val transition = rememberInfiniteTransition(label = "artwork-breath")
            val value by
                transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.018f,
                    animationSpec =
                        infiniteRepeatable(
                            animation = tween(durationMillis = 3_400, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse,
                        ),
                    label = "artwork-scale",
                )
            value
        } else {
            1f
        }
    val musicPulse =
        rememberMusicPulse(
            isPlaying = artworkAnimationsActive && prefs.playerRhythmEffects,
            reduceMotion = reduceMotion,
            trackKey = track.key,
            audio = controller.ports.audio,
        )
    val sharedSheetDragModifier =
        if (sheet != null) {
            Modifier.pointerInput(sheet, sheetTravelPx, reduceMotion) {
                detectVerticalDragGestures(
                    onDragStart = { sheet.beginDrag() },
                    onVerticalDrag = { change, dragAmount ->
                        val travel = sheetTravelPx.coerceAtLeast(1f)
                        val current = sheet.progress
                        val next = (current - dragAmount / travel).coerceIn(0f, 1f)
                        if (next < current && dragAmount > 0f) sheet.markExitIntent()
                        if (next != current) {
                            change.consume()
                            sheet.dragTo(next)
                        }
                    },
                    onDragEnd = {
                        if (sheet.progress < 0.82f) {
                            controller.closePlayer()
                        } else {
                            sheet.settle(1f, reduceMotion)
                        }
                    },
                    onDragCancel = {
                        if (sheet.progress < 0.82f) {
                            controller.closePlayer()
                        } else {
                            sheet.settle(1f, reduceMotion)
                        }
                    },
                )
            }
        } else {
            Modifier
        }
    val meteor = remember { CoverMeteorState() }
    LaunchedEffect(track.key) { meteor.reset() }
    val completeCoverLike = {
        if (state.player.isLiked) {
            controller.showMessage("《${track.title}》已在喜欢的音乐中")
        } else {
            controller.toggleLike()
        }
    }
    val openComments = { if (track.supportsComments) commentsOpen = true }
    val openLyrics = { lyricsOpen = true }
    val lyricsValue = (lyricsLoad as? LoadState.Success)?.value
    val playerActions =
        LocalExpressiveRegistries.current.playerActions.visibleActionsFor(
            PlayerActionContext(
                track = track,
                downloaded = player.downloadedKeys.contains(track.key) || track.downloaded,
                hasLyrics = lyricsValue?.lines?.isNotEmpty() == true,
                lyricsMessage = lyricsValue?.message,
                onOpenComments = openComments,
                onOpenLyrics = openLyrics,
                onOpenQualitySelector = { playbackQualityOpen = true },
            ),
        )

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (lyricsOpen) Modifier.clearAndSetSemantics {} else Modifier)
                .then(sharedSheetDragModifier)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            // Cover tint is scoped to the player only; other surfaces stay on the theme scheme.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(highlight.copy(alpha = 0.32f), Color.Transparent),
                        ),
                    ),
            )
            CoverMeteorOverlay(state = meteor, modifier = Modifier.fillMaxSize())
            BoxWithConstraints(Modifier.fillMaxSize().expressiveSafeDrawingPadding()) {
                val wide = maxWidth >= 720.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The cover ripple draws past the artwork bounds; keep the artwork/stage
                        // layer below the chrome column so it never paints over the controls.
                        BoxWithConstraints(
                            modifier = Modifier.weight(1.05f).fillMaxHeight().zIndex(-1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            val artSize = minOf(maxWidth * 0.82f, maxHeight * 0.62f)
                            PlayerArtwork(
                                track = track,
                                coverOption = coverShapeOption,
                                breathScale = artworkBreathScale,
                                pulse = musicPulse,
                                size = artSize,
                                meteor = meteor,
                                onCompleteLike = completeCoverLike,
                                rhythmEffectsEnabled = prefs.playerRhythmEffects,
                            )
                        }
                        Column(
                            modifier =
                                Modifier
                                    .weight(1.15f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 16.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            PlayerTopBar(
                                shapePickerShape = shapePickerButtonShape,
                                addToPlaylistShape = addToPlaylistButtonShape,
                                onOpenShapePicker = { shapePickerOpen = true },
                                onAddToPlaylist = { controller.openAddToPlaylist(track) },
                                onCollapse = requestPlayerCollapse,
                                showShapePicker = showShapePicker,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            Spacer(Modifier.height(14.dp))
                            PlayerStage(
                                track = track,
                                breathScale = artworkBreathScale,
                                pulse = musicPulse,
                                onPrevious = controller::previous,
                                onNext = controller::next,
                                onOpenArtist = onOpenArtist,
                                onOpenAlbum = onOpenAlbum,
                                rhythmEffectsEnabled = prefs.playerRhythmEffects,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                AudioFormatTag(
                                    trackKey = track.key,
                                    audioInfo = audioInfo,
                                    onClick = { audioInfoOpen = true },
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            PlaybackTransport(
                                plainShapes = plainShapes,
                                isPlaying = player.isPlaying,
                                positionMs = position,
                                durationMs = duration,
                                onTogglePlay = controller::togglePlay,
                                onSeekFraction = controller::seekToFraction,
                                onPrevious = controller::previous,
                                onNext = controller::next,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            PlayerBottomDock(
                                controller = controller,
                                state = state,
                                lyricsLoad = lyricsLoad,
                                actions = playerActions,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PlayerTopBar(
                            shapePickerShape = shapePickerButtonShape,
                            addToPlaylistShape = addToPlaylistButtonShape,
                            onOpenShapePicker = { shapePickerOpen = true },
                            onAddToPlaylist = { controller.openAddToPlaylist(track) },
                            onCollapse = requestPlayerCollapse,
                            showShapePicker = showShapePicker,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        // The cover ripple draws past the artwork bounds; keep the artwork/stage
                        // layer at the bottom so the top bar, capsule and dock stay unaffected.
                        BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth().zIndex(-1f),
                        ) {
                            // The artwork, the giant skip buttons and the song credits share the
                            // space above the playback capsule. Keep the skip + credits group
                            // vertically centered between the cover bottom and the capsule top so
                            // it never hugs the capsule when bubble space is no longer reserved.
                            val horizontalPadding = 20.dp
                            if (plainShapes) {
                                val artSize =
                                    minOf(
                                        maxWidth - horizontalPadding * 2 - 8.dp,
                                        340.dp,
                                        (maxHeight - 14.dp - 136.dp).coerceAtLeast(64.dp),
                                    )
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = horizontalPadding),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    PlayerArtwork(
                                        track = track,
                                        coverOption = coverShapeOption,
                                        breathScale = artworkBreathScale,
                                        pulse = musicPulse,
                                        size = artSize,
                                        meteor = meteor,
                                        onCompleteLike = completeCoverLike,
                                        rhythmEffectsEnabled = prefs.playerRhythmEffects,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    PlayerStage(
                                        track = track,
                                        breathScale = artworkBreathScale,
                                        pulse = musicPulse,
                                        onPrevious = controller::previous,
                                        onNext = controller::next,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum,
                                        rhythmEffectsEnabled = prefs.playerRhythmEffects,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                // The artwork, the giant skip buttons and the song credits share the
                                // space above the playback capsule. Keep the skip + credits group
                                // vertically centered between the cover bottom and the capsule top so
                                // it never hugs the capsule when bubble space is no longer reserved.
                                val stageHeight = (maxWidth * 0.42f).coerceIn(124.dp, 196.dp)
                                val topGap = 12.dp
                                val minStageGap = 12.dp
                                val artSize =
                                    minOf(
                                        maxWidth - horizontalPadding * 2 - 8.dp,
                                        340.dp,
                                        (maxHeight - topGap - stageHeight - minStageGap * 2)
                                            .coerceAtLeast(64.dp),
                                    )
                                val remainingGap =
                                    (maxHeight - topGap - artSize - stageHeight).coerceAtLeast(0.dp)
                                val stageGap = remainingGap / 2
                                val stageTop = topGap + artSize + stageGap
                                Box(
                                    modifier = Modifier.align(Alignment.TopCenter).offset(y = topGap),
                                ) {
                                    PlayerArtwork(
                                        track = track,
                                        coverOption = coverShapeOption,
                                        breathScale = artworkBreathScale,
                                        pulse = musicPulse,
                                        size = artSize,
                                        meteor = meteor,
                                        onCompleteLike = completeCoverLike,
                                        rhythmEffectsEnabled = prefs.playerRhythmEffects,
                                    )
                                }
                                PlayerStage(
                                    track = track,
                                    breathScale = artworkBreathScale,
                                    pulse = musicPulse,
                                    onPrevious = controller::previous,
                                    onNext = controller::next,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    rhythmEffectsEnabled = prefs.playerRhythmEffects,
                                    modifier =
                                        Modifier
                                            .align(Alignment.TopCenter)
                                            .offset(y = stageTop)
                                            .fillMaxWidth(),
                                )
                            }
                        }
                        AudioFormatTag(
                            trackKey = track.key,
                            audioInfo = audioInfo,
                            onClick = { audioInfoOpen = true },
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        PlaybackTransport(
                            plainShapes = plainShapes,
                            isPlaying = player.isPlaying,
                            positionMs = position,
                            durationMs = duration,
                            onTogglePlay = controller::togglePlay,
                            onSeekFraction = controller::seekToFraction,
                            onPrevious = controller::previous,
                            onNext = controller::next,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        PlayerBottomDock(
                            controller = controller,
                            state = state,
                            lyricsLoad = lyricsLoad,
                            actions = playerActions,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
            if (state.queueExpanded) {
                QueueBottomSheet(controller = controller, state = state)
            }
            if (commentsOpen && track.supportsComments) {
                CommentsSheet(
                    track = track,
                    comments = controller.ports.comments,
                    onDismiss = { commentsOpen = false },
                    onLogin = {
                        commentsOpen = false
                        controller.push(AppRoute.Accounts)
                    },
                    onMessage = controller::showMessage,
                )
            }
            if (shapePickerOpen && showShapePicker) {
                PlayerCoverShapeSheet(
                    currentId = coverShapeOption.id,
                    autoPolygon = ExpressiveShapes.trackCover(track.key),
                    onSelect = { option ->
                        controller.setPlayerCoverShape(option.id)
                        shapePickerOpen = false
                    },
                    onDismiss = { shapePickerOpen = false },
                )
            }
            if (audioInfoOpen) {
                TrackAudioInfoDialog(
                    trackKey = track.key,
                    audioInfo = audioInfo,
                    onDismiss = { audioInfoOpen = false },
                )
            }
            if (playbackQualityOpen) {
                PlaybackQualitySheet(
                    track = track,
                    currentLevel = player.currentQualityLevel ?: prefs.wifiQuality,
                    loadOptions = { controller.ports.player.playbackQualities(track) },
                    onSelect = { option ->
                        playbackQualityOpen = false
                        controller.setPlaybackQuality(option.level, option.label)
                    },
                    onDismiss = { playbackQualityOpen = false },
                )
            }
        }
        LyricsSlideHost(
            open = lyricsOpen,
            onClosed = { lyricsOpen = false },
            reduceMotion = reduceMotion,
            swipeBackEnabled = !state.queueExpanded && !commentsOpen && !(shapePickerOpen && showShapePicker),
        ) { requestClose ->
            LyricsPage(
                track = track,
                lyricsLoad = lyricsLoad,
                state = state,
                controller = controller,
                onClose = requestClose,
                modifier = Modifier.fillMaxSize(),
                sidePanel = dockSidePanel,
            )
        }
    }
}

internal fun playerCoverVisualScale(
    roundedRectCover: Boolean,
    rhythmEffectsEnabled: Boolean,
): Float = if (roundedRectCover && rhythmEffectsEnabled) ROUNDED_RECT_COVER_SCALE else 1f

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerArtwork(
    track: TrackUi,
    coverOption: PlayerCoverShapeOption,
    breathScale: Float,
    pulse: MusicPulseState?,
    size: Dp,
    meteor: CoverMeteorState,
    onCompleteLike: () -> Unit,
    rhythmEffectsEnabled: Boolean = true,
) {
    val reduceMotion = LocalReduceMotion.current
    val plainShapes = LocalPlainShapes.current
    val roundedRectCover = coverOption.roundedRect || plainShapes
    val scope = rememberCoroutineScope()
    val latestCompleteLike by rememberUpdatedState(onCompleteLike)
    var holding by remember(track.key) { mutableStateOf(false) }
    val visualSize = size * playerCoverVisualScale(roundedRectCover, rhythmEffectsEnabled)
    val outerSize = if (plainShapes) visualSize else size
    val density = LocalDensity.current
    val visualSizePx = with(density) { visualSize.toPx() }.coerceAtLeast(1f)
    val roundedRadiusFraction =
        with(density) {
            val radiusPx = (visualSizePx * 0.16f).coerceIn(12.dp.toPx(), 32.dp.toPx())
            (radiusPx / visualSizePx).coerceIn(0f, 0.5f)
        }
    val roundedPolygon =
        remember(roundedRadiusFraction) {
            ExpressiveShapes.playerCoverRoundedRectPolygon(roundedRadiusFraction)
        }
    val coverShape =
        rememberMorphingCoverShape(
            roundedRect = coverOption.roundedRect,
            roundedRectPolygon = roundedPolygon,
            polygon = coverOption.resolve(track.key),
            reduceMotion = reduceMotion,
        )
    val holdModifier =
        Modifier
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                meteor.updateCoverBounds(
                    centerInRoot = bounds.center,
                    radiusPx = minOf(bounds.width, bounds.height) / 2f,
                )
            }.pointerInput(track.key, reduceMotion) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var releasedEarly = false
                    var abandoned = false
                    val timedOut =
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    abandoned = true
                                    break
                                }
                                if (!change.pressed) {
                                    releasedEarly = true
                                    break
                                }
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    abandoned = true
                                    break
                                }
                            }
                            true
                        } == null
                    if (timedOut && !releasedEarly && !abandoned) {
                        holding = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                            }
                        } finally {
                            holding = false
                        }
                    }
                }
            }
    LaunchedEffect(holding, track.key, reduceMotion) {
        if (!holding) return@LaunchedEffect
        if (reduceMotion) {
            latestCompleteLike()
            return@LaunchedEffect
        }
        meteor.beginCharge()
        var completed = false
        try {
            var elapsed = 0f
            var last = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                elapsed += dt
                val progress = (elapsed / COVER_LIKE_CHARGE_SECONDS).coerceIn(0f, 1f)
                meteor.setCharge(progress)
                if (progress >= 1f) {
                    completed = true
                    meteor.triggerBurst()
                    latestCompleteLike()
                    scope.launch {
                        meteor.charge.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
                        )
                    }
                    scope.launch {
                        meteor.punch.snapTo(0f)
                        meteor.punch.animateTo(1f, tween(durationMillis = 70))
                        meteor.punch.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 340f))
                    }
                    break
                }
            }
        } finally {
            if (!completed && meteor.active) {
                meteor.stopEmission()
                scope.launch {
                    meteor.charge.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.56f, stiffness = 440f),
                    )
                }
            }
        }
    }
    Box(modifier = Modifier.size(outerSize), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.size(visualSize).then(holdModifier), contentAlignment = Alignment.Center) {
            CoverRipple(shape = coverShape, pulse = pulse, modifier = Modifier.fillMaxSize())
            CoverArt(
                url = track.coverUrl,
                contentDescription = "${track.title} 封面",
                modifier =
                    Modifier.fillMaxSize().graphicsLayer {
                        val energy = pulse?.energy ?: 0f
                        val onset = pulse?.onset ?: 0f
                        val beatPulse = pulse?.beatPulse ?: 0f
                        val scale =
                            breathScale *
                                (1f + 0.025f * energy + 0.06f * beatPulse + 0.015f * onset) *
                                (1f + 0.12f * meteor.charge.value + 0.06f * meteor.punch.value)
                        scaleX = scale
                        scaleY = scale
                    },
                shape = coverShape,
                edgeDp = 1024,
            )
        }
    }
}

private const val COVER_LIKE_CHARGE_SECONDS = 1.5f

@Composable
internal fun ExpressiveSeekBar(
    fraction: Float,
    isPlaying: Boolean,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    progressColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = (dragFraction ?: fraction).coerceIn(0f, 1f)
    val reduceMotion = LocalReduceMotion.current
    val gestureModifier =
        Modifier
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled, widthPx) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }.pointerInput(enabled, widthPx) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragFraction?.let(onSeek)
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, dragAmount ->
                    change.consume()
                    dragFraction = ((dragFraction ?: fraction) + dragAmount / widthPx).coerceIn(0f, 1f)
                }
            }
    val semanticsModifier =
        Modifier.semantics {
            contentDescription = "播放进度"
            progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
            customActions =
                listOf(
                    CustomAccessibilityAction("快进百分之十") {
                        if (enabled) {
                            onSeek((shown + 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                    CustomAccessibilityAction("快退百分之十") {
                        if (enabled) {
                            onSeek((shown - 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                )
        }
    Box(
        modifier = modifier.then(gestureModifier).then(semanticsModifier).height(42.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (MotionPolicy.useWavyProgress(isPlaying, reduceMotion)) {
            LinearWavyProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth(),
                color = progressColor,
                trackColor = trackColor,
                amplitude = { 4f },
            )
        } else {
            LinearProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = progressColor,
                trackColor = trackColor,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueBottomSheet(
    controller: AppController,
    state: AppUiState,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { controller.setQueueExpanded(false) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        QueueContent(
            controller = controller,
            state = state,
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md).padding(bottom = 24.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QueueContent(
    controller: AppController,
    state: AppUiState,
    modifier: Modifier = Modifier,
) {
    val queue = state.player.queue
    val listState = rememberLazyListState()
    val dragScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val lastStepTickAt = remember { longArrayOf(0L) }
    val dragState =
        rememberTrackDragReorderState(
            listState = listState,
            scope = dragScope,
            onPickUp = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
            onStep = {
                val now = SystemClock.uptimeMillis()
                if (now - lastStepTickAt[0] >= 35L) {
                    lastStepTickAt[0] = now
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
            },
            onDrop = { haptic.performHapticFeedback(HapticFeedbackType.GestureEnd) },
        )
    val stableKeys =
        remember(queue) {
            val seen = mutableMapOf<String, Int>()
            queue.map { track ->
                val occurrence = seen.getOrDefault(track.key, 0)
                seen[track.key] = occurrence + 1
                "${track.key}#$occurrence"
            }
        }
    val canDrag = queue.size > 1
    LaunchedEffect(stableKeys, canDrag) {
        dragState.sync(if (canDrag) stableKeys else emptyList())
    }
    // 拖动过程中实时按 dragState.orderedKeys 重排可见行，其余行让位动画与拖拽行跟手才能同时成立。
    val liveOrder = if (dragState.draggingKey != null) dragState.orderedKeys.toList() else null
    val displayedEntries =
        remember(queue, stableKeys, liveOrder) {
            val sourceKeys = liveOrder?.takeIf { it.size == queue.size } ?: stableKeys
            val byStableKey = stableKeys.zip(queue).toMap()
            sourceKeys.mapNotNull { key -> byStableKey[key]?.let { key to it } }
        }
    val currentStableKey = stableKeys.getOrNull(state.player.queueIndex)
    val latestStableKeys by rememberUpdatedState(stableKeys)
    val commitDragEnd: (String, List<String>) -> Unit = { draggedKey, nextOrder ->
        if (nextOrder.size == latestStableKeys.size) {
            val from = latestStableKeys.indexOf(draggedKey)
            val to = nextOrder.indexOf(draggedKey)
            if (from >= 0 && to >= 0 && from != to) {
                controller.moveQueueItem(from, to)
            }
        }
    }
    var rootWindowTop by remember { mutableFloatStateOf(0f) }
    var rootWindowLeft by remember { mutableFloatStateOf(0f) }
    var listWindowLeft by remember { mutableFloatStateOf(0f) }
    var listWindowWidth by remember { mutableFloatStateOf(0f) }
    Box(modifier = modifier) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coordinates ->
                        val position = coordinates.positionInWindow()
                        if (rootWindowTop != position.y) rootWindowTop = position.y
                        if (rootWindowLeft != position.x) rootWindowLeft = position.x
                    },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("播放队列", style = MaterialTheme.typography.titleLargeEmphasized)
                        Text(
                            "${queue.size} 首 · ${state.player.playMode.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = controller::cyclePlayMode) { Text("切换播放模式") }
                }
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp)
                            .onGloballyPositioned { coordinates ->
                                val position = coordinates.positionInWindow()
                                dragState.listWindowTop = position.y
                                if (listWindowLeft != position.x) listWindowLeft = position.x
                                val width = coordinates.size.width.toFloat()
                                if (listWindowWidth != width) listWindowWidth = width
                            },
                ) {
                    itemsIndexed(
                        displayedEntries,
                        key = { _, entry -> "$TRACK_ITEM_KEY_PREFIX${entry.first}" },
                    ) { displayIndex, entry ->
                        val stableKey = entry.first
                        val track = entry.second
                        val originalIndex = stableKeys.indexOf(stableKey)
                        val current = stableKey == currentStableKey
                        val dragging = canDrag && dragState.draggingKey == stableKey
                        val dragActive = dragState.draggingKey != null
                        val latestOrder by rememberUpdatedState(stableKeys)
                        val latestOnDragFinished by rememberUpdatedState(commitDragEnd)
                        val dragModifier =
                            if (canDrag) {
                                // 拖动中的行只保留一个不可见的占位行（参与列表重排），实际跟手的卡片由悬浮层绘制。
                                Modifier
                                    .zIndex(if (dragging) 1f else 0f)
                                    .animateItem(
                                        placementSpec =
                                            if (dragActive) {
                                                // 自动滚动 + 实时重排时禁用位移动画，避免滚动与让位动画互相拉扯。
                                                snap()
                                            } else {
                                                spring(
                                                    stiffness = Spring.StiffnessMediumLow,
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                )
                                            },
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                    ).pointerInput(stableKey, canDrag) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { offset ->
                                                dragState.beginDrag(stableKey, offset.y, latestOrder)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragState.dragBy(stableKey, dragAmount.y)
                                            },
                                            onDragEnd = {
                                                val draggedKey = dragState.draggingKey
                                                val changed = dragState.finishDrag(stableKey)
                                                if (draggedKey != null && changed != null) {
                                                    latestOnDragFinished(draggedKey, changed)
                                                }
                                            },
                                            onDragCancel = { dragState.cancelDrag(stableKey) },
                                        )
                                    }.graphicsLayer { alpha = if (dragging) 0f else 1f }
                            } else {
                                Modifier
                            }
                        TrackRow(
                            track = track,
                            index = displayIndex,
                            isCurrent = current,
                            isPlaying = current && state.player.isPlaying,
                            modifier = Modifier.fillMaxWidth().then(dragModifier),
                            onClick =
                                if (dragActive) {
                                    null
                                } else if (originalIndex >= 0) {
                                    { controller.playQueueIndex(originalIndex) }
                                } else {
                                    null
                                },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        IconButton(
                                            onClick = { controller.moveQueueItem(originalIndex, originalIndex - 1) },
                                            enabled = !dragActive && originalIndex > 0,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = "上移《${track.title}》",
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { controller.moveQueueItem(originalIndex, originalIndex + 1) },
                                            enabled = !dragActive && originalIndex in 0 until queue.lastIndex,
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = "下移《${track.title}》",
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(36.dp)
                                                .semantics {
                                                    contentDescription = "拖动《${track.title}》调整顺序"
                                                },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.DragHandle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
            val draggedKey = dragState.draggingKey
            if (canDrag && draggedKey != null) {
                val draggedIndex = displayedEntries.indexOfFirst { it.first == draggedKey }
                val draggedEntry = displayedEntries.getOrNull(draggedIndex)
                if (draggedEntry != null) {
                    QueueDragOverlay(
                        track = draggedEntry.second,
                        index = draggedIndex,
                        isCurrent = draggedKey == currentStableKey,
                        isPlaying = draggedKey == currentStableKey && state.player.isPlaying,
                        dragState = dragState,
                        listWindowLeft = listWindowLeft,
                        listWindowWidth = listWindowWidth,
                        rootWindowTop = rootWindowTop,
                        rootWindowLeft = rootWindowLeft,
                    )
                }
            }
        }
    }
}

/** 拖动中的悬浮队列行：位置只跟手指抓取偏移走，列表实时重排或自动滚动时槽位切换不会让卡片闪跳。 */
@Composable
private fun QueueDragOverlay(
    track: TrackUi,
    index: Int?,
    isCurrent: Boolean,
    isPlaying: Boolean,
    dragState: TrackDragReorderState,
    listWindowLeft: Float,
    listWindowWidth: Float,
    rootWindowTop: Float,
    rootWindowLeft: Float,
) {
    val density = LocalDensity.current
    val dragShape = remember { RoundedCornerShape(22.dp) }
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val borderColor = MaterialTheme.colorScheme.primary
    val overlayWidth = with(density) { listWindowWidth.toDp() }
    val overlayX = (listWindowLeft - rootWindowLeft).roundToInt()
    TrackRow(
        track = track,
        index = index,
        isCurrent = isCurrent,
        isPlaying = isPlaying,
        onClick = null,
        modifier =
            Modifier
                .offset {
                    IntOffset(
                        overlayX,
                        (dragState.draggedTopWindowY() - rootWindowTop).roundToInt(),
                    )
                }.width(overlayWidth)
                .zIndex(10f),
        containerModifier =
            Modifier
                .clip(dragShape)
                .background(containerColor)
                .border(BorderStroke(1.dp, borderColor.copy(alpha = 0.32f)), dragShape),
    )
}

@Composable
private fun rememberPalette(
    url: String?,
    artwork: ArtworkPort,
): List<Color> {
    var palette by remember(url) { mutableStateOf<List<Color>>(emptyList()) }
    LaunchedEffect(url) {
        palette =
            if (url.isNullOrBlank()) {
                emptyList()
            } else {
                runCatching { artwork.palette(url) }.getOrNull()?.map { Color(it) } ?: emptyList()
            }
    }
    return palette
}

internal fun formatTime(ms: Long): String {
    val totalSeconds = (abs(ms) / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

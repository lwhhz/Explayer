package com.asmusic.expressive.ui.registry

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import com.asmusic.expressive.ui.port.ArtistUi
import com.asmusic.expressive.ui.port.TrackUi

/**
 * 歌手页动作的目标描述。
 *
 * 页面只填写原始描述（歌手、详情标题、已加载曲目与当前已登录平台），
 * 是否展示「收藏歌单」等动作由贡献者根据这些能力描述判断，通用页面不写平台或功能条件。
 */
@Immutable
data class ArtistActionTarget(
    val artist: ArtistUi,
    val title: String = artist.name,
    val tracks: List<TrackUi> = emptyList(),
    val loggedInPlatformIds: Set<String> = emptySet(),
)

/** 歌手页动作的不可变描述。 */
@Immutable
data class ArtistActionSpec(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val contentDescription: String? = null,
)

/** 歌手页动作贡献者：如「收藏歌单」由默认贡献者注册，测试也可注册假动作。 */
fun interface ArtistActionProvider {
    fun actions(target: ArtistActionTarget): List<ArtistActionSpec>
}

/**
 * 歌手页动作注册表：页面顶栏只渲染 [actionsFor] 返回的菜单项并调用 [perform]，
 * 新增歌手动作只注册贡献者与处理器，不修改歌手页或顶栏组件。
 */
class ArtistActionRegistry {
    private val providers = mutableListOf<ArtistActionProvider>()
    private val handlers = mutableMapOf<String, (ArtistActionTarget) -> Unit>()

    fun register(provider: ArtistActionProvider): ArtistActionRegistry = apply { providers += provider }

    fun registerHandler(
        actionId: String,
        handler: (ArtistActionTarget) -> Unit,
    ): ArtistActionRegistry = apply { handlers[actionId] = handler }

    fun actionsFor(target: ArtistActionTarget): List<ArtistActionSpec> {
        val merged = LinkedHashMap<String, ArtistActionSpec>()
        providers.forEach { provider ->
            provider.actions(target).forEach { spec ->
                if (spec.id.isBlank() || spec.label.isBlank()) return@forEach
                val existing = merged[spec.id]
                if (existing == null || spec.priority > existing.priority) merged[spec.id] = spec
            }
        }
        return merged.values.sortedWith(compareByDescending<ArtistActionSpec> { it.priority }.thenBy { it.id })
    }

    /** 执行已注册且可用的歌手动作；动作未声明、被禁用或没有处理器时返回 false。 */
    fun perform(
        actionId: String,
        target: ArtistActionTarget,
    ): Boolean {
        val spec = actionsFor(target).firstOrNull { it.id == actionId } ?: return false
        if (!spec.enabled) return false
        val handler = handlers[actionId] ?: return false
        handler(target)
        return true
    }
}

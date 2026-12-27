package com.kyant.backdrop.catalog

import android.content.Context
import com.kyant.backdrop.catalog.appstore.Platform
import com.kyant.backdrop.catalog.appstore.PlatformBridge

/** Android implementation of the commonMain platform services. */
class AndroidBridge(
    private val context: Context,
) : PlatformBridge {
    private val prefs by lazy {
        context.getSharedPreferences("appstore_installs", Context.MODE_PRIVATE)
    }

    override fun copy(text: String) {
        runCatching {
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
            clipboard.setPrimaryClip(
                android.content.ClipData.newPlainText("Explayer 自检结果", text),
            )
        }
    }

    override fun loadInstalled(): Set<String> =
        runCatching {
            prefs.getStringSet("installed", emptySet())?.toSet() ?: emptySet()
        }.getOrDefault(emptySet())

    override fun saveInstalled(ids: Set<String>) {
        prefs.edit().putStringSet("installed", ids).apply()
    }
}

fun installPlatformBridge(context: Context) {
    Platform.bridge = AndroidBridge(context.applicationContext)
}

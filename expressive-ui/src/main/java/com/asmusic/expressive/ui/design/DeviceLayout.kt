package com.asmusic.expressive.ui.design

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Device form factor for the Expressive front end.
 *
 * Phone and tablet run separate front-end shells ([com.asmusic.expressive.ui.shell.PhoneAppShell] /
 * [com.asmusic.expressive.ui.shell.TabletAppShell]); the class is derived from the device's
 * smallest width rather than the current window width, so rotating or resizing a window never
 * flips the user between the phone and tablet layouts.
 */
enum class AppDeviceClass { Phone, Tablet }

/** Android's conventional breakpoint between phones and tablets (smallest width). */
const val TABLET_SMALLEST_WIDTH_DP = 600

fun appDeviceClassFor(smallestScreenWidthDp: Int): AppDeviceClass =
    if (smallestScreenWidthDp >= TABLET_SMALLEST_WIDTH_DP) {
        AppDeviceClass.Tablet
    } else {
        AppDeviceClass.Phone
    }

/** Current device class, provided once at the app root. */
val LocalAppDeviceClass = staticCompositionLocalOf { AppDeviceClass.Phone }

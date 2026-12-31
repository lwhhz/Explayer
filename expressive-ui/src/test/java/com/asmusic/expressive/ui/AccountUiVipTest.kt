package com.asmusic.expressive.ui

import com.asmusic.expressive.ui.port.AccountUi
import com.asmusic.expressive.ui.port.showsNeteaseVip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountUiVipTest {
    @Test
    fun neteaseVipTagRequiresLoggedInNeteaseAccountWithVip() {
        assertTrue(AccountUi(platformId = "wy", label = "网易云音乐", loggedIn = true, vip = true).showsNeteaseVip())
        assertFalse(AccountUi(platformId = "wy", label = "网易云音乐", loggedIn = true, vip = false).showsNeteaseVip())
        assertFalse(AccountUi(platformId = "wy", label = "网易云音乐", loggedIn = false, vip = true).showsNeteaseVip())
        assertFalse(AccountUi(platformId = "tx", label = "QQ 音乐", loggedIn = true, vip = true).showsNeteaseVip())
    }
}

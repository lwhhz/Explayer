package com.kyant.backdrop.catalog

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeteaseVipParseTest {
    @Test
    fun parsesRealVipInfoNestedExpiryAndLevel() {
        val body =
            JSONObject(
                """
                {
                  "code": 200,
                  "data": {
                    "redVipLevel": 5,
                    "musicPackage": {"vipCode": 220, "expireTime": 1814111999000, "vipLevel": 5},
                    "associator": {"vipCode": 100, "expireTime": 1814111999000, "vipLevel": 5}
                  }
                }
                """.trimIndent(),
            )
        assertEquals(true, parseNeteaseVipInfo(body, nowMs = 1_798_700_000_000))
    }

    @Test
    fun expiredVipPackagesReturnFalseEvenIfLevelRemains() {
        val body =
            JSONObject(
                """
                {
                  "code": 200,
                  "data": {
                    "redVipLevel": 5,
                    "musicPackage": {"vipLevel": 5, "expireTime": 1000},
                    "associator": {"vipLevel": 5, "expireTime": 2000}
                  }
                }
                """.trimIndent(),
            )
        assertEquals(false, parseNeteaseVipInfo(body, nowMs = 3_000))
    }

    @Test
    fun unavailableResponseReturnsNullForCallerFallback() {
        assertNull(parseNeteaseVipInfo(null))
        assertNull(parseNeteaseVipInfo(JSONObject("""{"code": 301, "message": "需要登录"}""")))
        assertNull(parseNeteaseVipInfo(JSONObject("""{"code": 200, "data": {"userId": 1}}""")))
    }
}

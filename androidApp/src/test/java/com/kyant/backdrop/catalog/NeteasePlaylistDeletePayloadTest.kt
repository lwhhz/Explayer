package com.kyant.backdrop.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NeteasePlaylistDeletePayloadTest {
    @Test
    fun deletePayloadUsesIdsJsonArrayString() {
        val payload = neteasePlaylistDeletePayload(18795127112L)

        assertEquals("[18795127112]", payload.getString("ids"))
        assertFalse(payload.has("id"))
    }
}

package com.kyant.backdrop.catalog.rhythm

import com.asmusic.expressive.ui.audio.RhythmGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RhythmGridStoreTest {
    private fun tempDir(): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "rhythm-grid-test-${System.nanoTime()}")
        dir.mkdirs()
        return dir
    }

    private fun sampleGrid(): RhythmGrid =
        RhythmGrid(
            bpm = 123.45f,
            beatTimesMs = listOf(480.2f, 966.4f, 1_452.6f, 1_938.8f),
            confidence = 0.87f,
            durationMs = 240_000L,
        )

    @Test
    fun codecRoundTripPreservesFieldsAndRejectsMalformed() {
        val grid = sampleGrid()
        val text = RhythmGridCodec.encode(grid, savedAtMs = 1_700_000_000_000L)
        val decoded = RhythmGridCodec.decode(text)
        assertNotNull(decoded)
        assertEquals(grid.bpm, decoded!!.bpm, 0.001f)
        assertEquals(grid.confidence, decoded.confidence, 0.001f)
        assertEquals(grid.durationMs, decoded.durationMs)
        assertEquals(grid.engine, decoded.engine)
        assertEquals(grid.formatVersion, decoded.formatVersion)
        assertEquals(grid.beatTimesMs.size, decoded.beatTimesMs.size)
        assertEquals(480.2f, decoded.beatTimesMs.first(), 0.11f)
        assertEquals(1_700_000_000_000L, RhythmGridCodec.savedAtMs(text))

        assertNull(RhythmGridCodec.decode("not json"))
        assertNull(RhythmGridCodec.decode("""{"formatVersion":1,"bpm":120,"beatsMs":[]}"""))
        assertNull(RhythmGridCodec.decode("""{"formatVersion":99,"bpm":120,"beatsMs":[100]}"""))
        assertNull(RhythmGridCodec.decode("""{"formatVersion":1,"bpm":120,"beatsMs":[500,400]}"""))
    }

    @Test
    fun cacheKeyChangesWhenFileOrUriChanges() {
        val store = RhythmGridStore(tempDir())
        val base = store.keyFor("file:///music/a.flac", sizeBytes = 10_000L, modifiedMs = 1_000L)
        val same = store.keyFor("file:///music/a.flac", sizeBytes = 10_000L, modifiedMs = 1_000L)
        assertEquals(base, same)
        assertNotEquals(base, store.keyFor("file:///music/a.flac", sizeBytes = 10_001L, modifiedMs = 1_000L))
        assertNotEquals(base, store.keyFor("file:///music/a.flac", sizeBytes = 10_000L, modifiedMs = 1_001L))
        assertNotEquals(base, store.keyFor("file:///music/b.flac", sizeBytes = 10_000L, modifiedMs = 1_000L))
    }

    @Test
    fun storePersistsReadsAndEvicts() {
        val dir = tempDir()
        val now = 1_700_000_000_000L
        val store = RhythmGridStore(dir) { now }
        val key = store.keyFor("content://music/1", 12_345L, 999L)
        assertNull(store.read(key))

        assertTrue(store.write(key, sampleGrid()))
        val loaded = store.read(key)
        assertNotNull(loaded)
        assertEquals(123.45f, loaded!!.bpm, 0.001f)
        assertEquals(4, loaded.beatTimesMs.size)
        assertEquals(1, store.cachedCount())
        assertFalse(store.write(key, RhythmGrid(bpm = 0f, beatTimesMs = emptyList())))

        // 新存储实例重新读盘仍能命中（模拟进程重启）。
        assertEquals(4, RhythmGridStore(dir) { now }.read(key)!!.beatTimesMs.size)

        // 损坏文件返回 null。
        store.fileFor(key).writeText("{broken")
        assertNull(store.read(key))
    }

    @Test
    fun pruneRemovesOldAndExcessEntries() {
        val dir = tempDir()
        val now = 20_000_000_000L
        val store = RhythmGridStore(dir) { now }
        val oldKey = store.keyFor("old", 1L, 1L)
        val newKey = store.keyFor("new", 1L, 1L)
        val newerKey = store.keyFor("newer", 1L, 1L)
        store.write(oldKey, sampleGrid())
        store.write(newKey, sampleGrid())
        store.write(newerKey, sampleGrid())
        store.fileFor(oldKey).setLastModified(now - RhythmGridStore.DEFAULT_MAX_AGE_MS - 1_000L)
        store.fileFor(newKey).setLastModified(now - 5_000L)
        store.fileFor(newerKey).setLastModified(now - 1_000L)

        // 过期条目 + 只保留 1 个文件。
        assertEquals(2, store.prune(maxAgeMs = RhythmGridStore.DEFAULT_MAX_AGE_MS, maxFiles = 1))
        assertEquals(1, store.cachedCount())
        val remaining =
            dir.listFiles()!!
                .first { it.name.endsWith(".json") }
                .name
                .removeSuffix(".json")
        assertEquals(newerKey, remaining)
    }
}

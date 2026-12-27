package com.kyant.backdrop.catalog.expressive

import com.asmusic.expressive.ui.port.FolderPlaylistMeta
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderPlaylistMatchPolicyTest {
    private val treeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FAlbums"
    private val uriA = "$treeUri/document/a.flac"
    private val uriB = "$treeUri/document/b.mp3"
    private val uriC = "$treeUri/document/c.m4a"
    private val outsideUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FOther/document/out.mp3"

    private fun song(
        sourceId: String = uriA,
        name: String = "歌曲",
        coverUrl: String? = null,
        embeddedArtwork: Boolean = false,
        embeddedLyrics: Boolean = false,
    ): Song =
        Song(
            id = 7L,
            name = name,
            artist = "歌手",
            album = "专辑",
            coverUrl = coverUrl,
            platform = MusicPlatform.Local,
            sourceId = sourceId,
            sizeBytes = 1024L,
            hasEmbeddedArtwork = embeddedArtwork,
            hasEmbeddedLyrics = embeddedLyrics,
        )

    private fun metadata(
        status: String,
        total: Int,
        matched: Int,
        matchedUris: String? = null,
    ): Map<String, String> =
        buildMap {
            put(FolderPlaylistMeta.KEY_TREE_URI, treeUri)
            put(FolderPlaylistMeta.KEY_ADAPT_STATUS, status)
            put(FolderPlaylistMeta.KEY_ADAPT_TOTAL, total.toString())
            put(FolderPlaylistMeta.KEY_ADAPT_MATCHED, matched.toString())
            put(FolderPlaylistMeta.KEY_ADAPT_UPDATED_AT, "100")
            if (matchedUris != null) put(FolderPlaylistMeta.KEY_ADAPT_MATCHED_URIS, matchedUris)
        }

    @Test
    fun locallyCompleteRequiresBothEmbeddedArtworkAndLyrics() {
        assertTrue(FolderPlaylistMatchPolicy.isLocallyComplete(song(embeddedArtwork = true, embeddedLyrics = true)))
        assertFalse(FolderPlaylistMatchPolicy.isLocallyComplete(song(embeddedArtwork = true)))
        assertFalse(FolderPlaylistMatchPolicy.isLocallyComplete(song(embeddedLyrics = true)))
        assertFalse(FolderPlaylistMatchPolicy.isLocallyComplete(song(coverUrl = "https://img/online.jpg")))
    }

    @Test
    fun allLyricoCompletedSongsTurnStalePartialPlaylistIntoAdapted() {
        val songs =
            listOf(
                song(uriA, embeddedArtwork = true, embeddedLyrics = true),
                song(uriB, embeddedArtwork = true, embeddedLyrics = true),
            )
        val updated =
            FolderPlaylistMatchPolicy.reconcile(
                metadata = metadata(FolderPlaylistMeta.ADAPT_PARTIAL, total = 2, matched = 0),
                songs = songs,
                treeUri = treeUri,
                now = 500,
            )
        assertEquals(FolderPlaylistMeta.ADAPT_COMPLETED, updated[FolderPlaylistMeta.KEY_ADAPT_STATUS])
        assertEquals("2", updated[FolderPlaylistMeta.KEY_ADAPT_TOTAL])
        assertEquals("2", updated[FolderPlaylistMeta.KEY_ADAPT_MATCHED])
        assertEquals("500", updated[FolderPlaylistMeta.KEY_ADAPT_UPDATED_AT])
    }

    @Test
    fun matchedUrisUnionWithLocallyCompleteSongsAndIgnoresOutsideSongs() {
        val songs =
            listOf(
                song(uriA, coverUrl = "https://img/a.jpg"),
                song(uriB, embeddedArtwork = true, embeddedLyrics = true),
                song(uriC, embeddedArtwork = true),
                song(outsideUri, embeddedArtwork = true, embeddedLyrics = true),
            )
        val updated =
            FolderPlaylistMatchPolicy.reconcile(
                metadata =
                    metadata(
                        FolderPlaylistMeta.ADAPT_PARTIAL,
                        total = 3,
                        matched = 1,
                        matchedUris = FolderPlaylistMatchPolicy.encodeMatchedUris(setOf(uriA)),
                    ),
                songs = songs,
                treeUri = treeUri,
                now = 500,
            )
        assertEquals(FolderPlaylistMeta.ADAPT_PARTIAL, updated[FolderPlaylistMeta.KEY_ADAPT_STATUS])
        assertEquals("3", updated[FolderPlaylistMeta.KEY_ADAPT_TOTAL])
        assertEquals("2", updated[FolderPlaylistMeta.KEY_ADAPT_MATCHED])
    }

    @Test
    fun legacyMetadataWithoutMatchedUrisUsesOnlineCoverEvidenceAndOldCountLowerBound() {
        val songs =
            listOf(
                song(uriA, coverUrl = "https://img/a.jpg"),
                song(uriB, embeddedArtwork = true, embeddedLyrics = true),
            )
        val updated =
            FolderPlaylistMatchPolicy.reconcile(
                metadata = metadata(FolderPlaylistMeta.ADAPT_PARTIAL, total = 2, matched = 1),
                songs = songs,
                treeUri = treeUri,
                now = 500,
            )
        assertEquals(FolderPlaylistMeta.ADAPT_COMPLETED, updated[FolderPlaylistMeta.KEY_ADAPT_STATUS])
        assertEquals("2", updated[FolderPlaylistMeta.KEY_ADAPT_MATCHED])
    }

    @Test
    fun settledPartialWithoutNewEvidenceKeepsExistingCount() {
        val songs = listOf(song(uriA), song(uriB))
        val original = metadata(FolderPlaylistMeta.ADAPT_PARTIAL, total = 2, matched = 1)
        val reconciled =
            FolderPlaylistMatchPolicy.reconcile(
                metadata = original,
                songs = songs,
                treeUri = treeUri,
                now = 500,
            )
        assertSame(original, reconciled)
    }

    @Test
    fun unsettledStatusOnlyUpgradesWhenAllManagedSongsBecomeLocallyComplete() {
        val partialComplete =
            listOf(
                song(uriA, embeddedArtwork = true, embeddedLyrics = true),
                song(uriB),
            )
        val pending = metadata(FolderPlaylistMeta.ADAPT_PENDING, total = 2, matched = 0)
        assertSame(
            pending,
            FolderPlaylistMatchPolicy.reconcile(pending, partialComplete, treeUri, 500),
        )
        assertSame(
            pending,
            FolderPlaylistMatchPolicy.reconcile(pending, partialComplete, treeUri, 500, includeUnsettled = true),
        )

        val allComplete =
            listOf(
                song(uriA, embeddedArtwork = true, embeddedLyrics = true),
                song(uriB, embeddedArtwork = true, embeddedLyrics = true),
            )
        val failed = metadata(FolderPlaylistMeta.ADAPT_FAILED, total = 2, matched = 0)
        assertSame(failed, FolderPlaylistMatchPolicy.reconcile(failed, allComplete, treeUri, 500))
        val upgraded =
            FolderPlaylistMatchPolicy.reconcile(failed, allComplete, treeUri, 500, includeUnsettled = true)
        assertEquals(FolderPlaylistMeta.ADAPT_COMPLETED, upgraded[FolderPlaylistMeta.KEY_ADAPT_STATUS])
        assertEquals("2", upgraded[FolderPlaylistMeta.KEY_ADAPT_MATCHED])
    }

    @Test
    fun runningStatusIsNeverOverwritten() {
        val songs = listOf(song(uriA, embeddedArtwork = true, embeddedLyrics = true))
        val running = metadata(FolderPlaylistMeta.ADAPT_RUNNING, total = 1, matched = 0)
        assertSame(running, FolderPlaylistMatchPolicy.reconcile(running, songs, treeUri, 500, includeUnsettled = true))
    }

    @Test
    fun matchedUrisEncodeDecodeRoundTripAndDropBlankValues() {
        val encoded = FolderPlaylistMatchPolicy.encodeMatchedUris(setOf(uriB, uriA, " "))
        assertEquals(setOf(uriA, uriB), FolderPlaylistMatchPolicy.decodeMatchedUris(encoded))
        assertTrue(FolderPlaylistMatchPolicy.decodeMatchedUris("not json").isEmpty())
    }
}

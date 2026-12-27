package com.powertether.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaResumePlannerTest {

    private val amazonColdBootActions =
        MediaResumePlanner.ACTION_PLAY_FROM_MEDIA_ID or
            MediaResumePlanner.ACTION_PLAY_FROM_SEARCH or
            MediaResumePlanner.ACTION_PLAY_FROM_URI // 11264L

    @Test
    fun `cold boot amazon music skips PLAY and prioritizes queueTitle then track then fallback`() {
        val snapshot = MediaResumeSnapshot(
            packageName = "com.amazon.mp3",
            title = "アイドル",
            artist = "YOASOBI",
            album = "THE BOOK 3",
            queueTitle = "ドライブお気に入り",
            mediaId = "amzn-track-123",
            savedAtWallMs = 1000L
        )

        val plan = MediaResumePlanner.buildPlan(
            snapshot = snapshot,
            fallbackQuery = "マイ・サウンドトラック",
            sessionHasQueue = false,
            supportedActions = amazonColdBootActions
        )

        assertFalse(plan.any { it is MediaResumeAction.PlayCurrentSession })
        assertTrue(plan[0] is MediaResumeAction.PlayFromSearch)
        assertEquals("ドライブお気に入り", (plan[0] as MediaResumeAction.PlayFromSearch).query)
        assertEquals(MediaSearchFocus.PLAYLIST, (plan[0] as MediaResumeAction.PlayFromSearch).focus)

        assertTrue(plan[1] is MediaResumeAction.PlayFromSearch)
        assertEquals("アイドル YOASOBI", (plan[1] as MediaResumeAction.PlayFromSearch).query)
        assertEquals(MediaSearchFocus.AUDIO, (plan[1] as MediaResumeAction.PlayFromSearch).focus)

        assertTrue(plan[2] is MediaResumeAction.PlayFromMediaId)
        assertEquals("amzn-track-123", (plan[2] as MediaResumeAction.PlayFromMediaId).mediaId)

        assertTrue(plan.any { it is MediaResumeAction.PlayFromSearch && it.query == "マイ・サウンドトラック" })
        assertTrue(plan.last() is MediaResumeAction.PlayFromSearch && (plan.last() as MediaResumeAction.PlayFromSearch).query.isEmpty())
    }

    @Test
    fun `active queue with PLAY support tries PlayCurrentSession first`() {
        val plan = MediaResumePlanner.buildPlan(
            snapshot = null,
            fallbackQuery = "マイ・サウンドトラック",
            sessionHasQueue = true,
            supportedActions = MediaResumePlanner.ACTION_PLAY or amazonColdBootActions
        )

        assertEquals(MediaResumeAction.PlayCurrentSession, plan.first())
    }

    @Test
    fun `url fallback generates PlayFromUri action`() {
        val plan = MediaResumePlanner.buildPlan(
            snapshot = null,
            fallbackQuery = "https://music.amazon.co.jp/playlists/B0EXAMPLE",
            sessionHasQueue = false,
            supportedActions = amazonColdBootActions
        )

        assertTrue(plan.first() is MediaResumeAction.PlayFromUri)
        assertEquals(
            "https://music.amazon.co.jp/playlists/B0EXAMPLE",
            (plan.first() as MediaResumeAction.PlayFromUri).uri
        )
    }

    @Test
    fun `snapshot ignores generic queue titles like 再生キュー`() {
        val genericOnly = MediaResumeSnapshot(
            packageName = "com.amazon.mp3",
            queueTitle = "再生キュー"
        )
        assertFalse(genericOnly.hasMeaningfulContent())
        assertEquals("", genericOnly.effectiveQueueTitle())

        val withTrack = MediaResumeSnapshot(
            packageName = "com.amazon.mp3",
            title = "インフェルノ",
            artist = "Mrs. GREEN APPLE",
            queueTitle = "再生キュー"
        )
        assertEquals("インフェルノ / Mrs. GREEN APPLE", withTrack.displaySummary())

        val plan = MediaResumePlanner.buildPlan(
            snapshot = withTrack,
            fallbackQuery = "マイ・サウンドトラック",
            sessionHasQueue = false,
            supportedActions = amazonColdBootActions
        )
        assertTrue(plan.first() is MediaResumeAction.PlayFromSearch)
        assertEquals("インフェルノ Mrs. GREEN APPLE", (plan.first() as MediaResumeAction.PlayFromSearch).query)
    }

    @Test
    fun `snapshot displaySummary formats meaningfully`() {
        val snapshot = MediaResumeSnapshot(
            packageName = "com.amazon.mp3",
            title = "夜に駆ける",
            artist = "YOASOBI",
            queueTitle = "通勤リスト"
        )
        assertTrue(snapshot.hasMeaningfulContent())
        assertEquals("キュー: 通勤リスト ・ 夜に駆ける / YOASOBI", snapshot.displaySummary())
    }
}

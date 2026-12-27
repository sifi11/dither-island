package dev.sifi11.materialisland

import dev.sifi11.materialisland.island.IslandEvent
import dev.sifi11.materialisland.island.LiveProgress
import dev.sifi11.materialisland.service.NotificationFeed
import dev.sifi11.materialisland.service.PostedNotification
import dev.sifi11.materialisland.service.ProgressBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationFeedTest {
    private var time = 0L
    private var followsProgress = true
    private val popped = mutableListOf<String>()
    /** Every progress reported, as "key fraction", or null for none. */
    private val progress = mutableListOf<String?>()
    private val feed = NotificationFeed(
        followsProgress = { followsProgress }, now = { time },
        post = { popped += it.text }, onProgress = { p -> progress += p?.let { "${it.key} ${it.fraction}" } },
    )

    private fun note(
        text: String = "hi", key: String = "a", title: String = "Sam", own: Boolean = false, media: Boolean = false,
        ongoing: Boolean = false, groupSummary: Boolean = false, silent: Boolean = false, alertsOnce: Boolean = false,
        bar: ProgressBar? = null,
    ) = PostedNotification(
        key, title, text, own, media, ongoing, groupSummary, silent, alertsOnce, bar, contentIntent = null,
        toEvent = { IslandEvent.Notification(key, "app", "App", title, text, null, null, null) },
        toProgress = { LiveProgress(key, "app", "App", title, null, null, null) },
    )

    private fun download(value: Int, key: String = "a", max: Int = 100, indeterminate: Boolean = false) =
        note(key = key, ongoing = true, bar = ProgressBar(value, max, indeterminate))

    // Popping out

    @Test fun aNewNotificationPops() {
        feed.posted(note("hi"))
        assertEquals(listOf("hi"), popped)
    }

    @Test fun onesNotMeantToInterruptDoNot() {
        listOf(
            note(own = true), note(media = true), note(ongoing = true), note(groupSummary = true), note(silent = true),
            note(title = " ", text = ""),
        ).forEach(feed::posted)
        assertEquals(emptyList<String>(), popped)
    }

    @Test fun repostingTheSameWordsDoesNotPopAgain() {
        feed.posted(note("hi"))
        time += 60_000
        feed.posted(note("hi"))
        assertEquals(listOf("hi"), popped)
    }

    @Test fun newWordsPopAgainUnlessTheyComeAtOnce() {
        feed.posted(note("one"))
        time += 1_999
        feed.posted(note("two"))
        time += 1
        feed.posted(note("three"))
        assertEquals(listOf("one", "three"), popped)
    }

    @Test fun updatesThatAskNotToAlertStayQuiet() {
        feed.posted(note("one", alertsOnce = true))
        time += 60_000
        feed.posted(note("two", alertsOnce = true))
        assertEquals(listOf("one"), popped)
    }

    @Test fun aRemovedNotificationIsNewWhenItReturns() {
        feed.posted(note("hi"))
        feed.removed("a")
        feed.posted(note("hi"))
        assertEquals(listOf("hi", "hi"), popped)
    }

    @Test fun afterVeryManyTheLatestAreStillRemembered() {
        repeat(201) { feed.posted(note(key = "$it")) }
        popped.clear()
        for (i in 101..200) feed.posted(note(key = "$i"))
        assertEquals(emptyList<String>(), popped)
    }

    // Progress

    @Test fun progressIsFollowedInsteadOfPopping() {
        feed.posted(download(25))
        feed.posted(download(50))
        assertEquals(listOf("a 0.25", "a 0.5"), progress)
        assertEquals(emptyList<String>(), popped)
    }

    @Test fun tinyStepsAreNotReported() {
        feed.posted(download(500, max = 1000))
        feed.posted(download(505, max = 1000))
        assertEquals(listOf("a 0.5"), progress)
    }

    @Test fun unknownProgressHasNoFraction() {
        feed.posted(download(0, max = 0, indeterminate = true))
        assertEquals(listOf("a null"), progress)
    }

    @Test fun theLatestUpdatedShowsAndTheOtherReturnsWhenItEnds() {
        feed.posted(download(25, key = "a"))
        feed.posted(download(25, key = "b"))
        feed.posted(download(50, key = "a"))
        feed.removed("a")
        assertEquals(listOf("a 0.25", "b 0.25", "a 0.5", "b 0.25"), progress)
    }

    @Test fun finishingEndsItWithoutPopping() {
        feed.posted(download(50))
        feed.posted(download(100))
        assertNull(progress.last())
        assertEquals(emptyList<String>(), popped)
    }

    @Test fun aPlainNotificationInItsPlaceEndsItAndPops() {
        feed.posted(download(50))
        feed.posted(note("Download complete"))
        assertNull(progress.last())
        assertEquals(listOf("Download complete"), popped)
    }

    @Test fun switchedOffProgressNeitherShowsNorPops() {
        followsProgress = false
        feed.posted(note(bar = ProgressBar(1, 2, false)))
        assertEquals(emptyList<String?>(), progress)
        assertEquals(emptyList<String>(), popped)
    }

    @Test fun catchingUpFollowsProgressButPopsNothing() {
        feed.catchUp(listOf(note(key = "old"), download(25)))
        assertEquals(listOf("a 0.25"), progress)
        assertEquals(emptyList<String>(), popped)
    }

    @Test fun disconnectingLetsGoOfProgress() {
        feed.posted(download(25))
        feed.disconnected()
        feed.removed("a")
        assertEquals(listOf("a 0.25", null), progress)
    }
}

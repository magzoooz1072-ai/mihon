package eu.kanade.tachiyomi.ui.browse.source.genresearch

import io.kotest.matchers.shouldBe
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class VideoSectionTest {

    private fun find(html: String) = findVideoSection(Jsoup.parse(html, "https://example.org/"))

    @Test
    fun `finds links to videos`() {
        find("""<a href="/manga">Manga</a><a href="/videos/">Watch</a>""") shouldBe "https://example.org/videos/"
        find("""<a href="/v">Videos</a>""") shouldBe "https://example.org/v"
        find("""<a href="https://video.example.org/new-video">New</a>""") shouldBe
            "https://video.example.org/new-video"
    }

    @Test
    fun `finds players on the page itself`() {
        find("""<video src="a.mp4"></video>""") shouldBe "https://example.org/"
    }

    @Test
    fun `ignores genres and other platforms`() {
        find("""<a href="/genre/video-games">Video Games</a>""") shouldBe null
        find("""<a href="https://www.youtube.com/video/1">Video</a>""") shouldBe null
        find("""<a href="/manga">Manga</a>""") shouldBe null
    }

    @Test
    fun `recognizes the genre however it's typed`() {
        listOf("video", "Videos", "VIDEO ").forEach { isVideoGenre(it) shouldBe true }
        isVideoGenre("Video Games") shouldBe false
    }
}

package eu.kanade.tachiyomi.ui.browse.source.genresearch

import eu.kanade.tachiyomi.source.model.Filter
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class GenreFiltersTest {

    private class Toggle(name: String) : Filter.TriState(name)
    private class Check(name: String) : Filter.CheckBox(name)
    private class Genres(name: String, filters: List<Filter<*>>) : Filter.Group<Filter<*>>(name, filters)
    private class Choice(vararg options: String) : Filter.Select<String>("Genre", arrayOf(*options))
    private class Input(name: String) : Filter.Text(name)

    @Test
    fun `matches the ways sources spell a genre`() {
        listOf("Shounen", "shonen", "Shōnen", "SHONEN").forEach { normalizeGenre(it) shouldBe "shonen" }
        normalizeGenre("Science Fiction") shouldBe normalizeGenre("Sci-Fi")
        normalizeGenre("Sport") shouldBe normalizeGenre("Sports")
        normalizeGenre("Action") shouldBe "action"
    }

    @Test
    fun `selects only the genre asked for`() {
        val action = Toggle("Action")
        val shounen = Toggle("Shounen")
        selectGenre(listOf(Genres("Genres", listOf(action, shounen))), "shonen") shouldBe true
        action.isIgnored() shouldBe true
        shounen.isIncluded() shouldBe true
    }

    @Test
    fun `ignores filters that exclude genres`() {
        val excluded = Check("Romance")
        selectGenre(listOf(Genres("Exclude genres", listOf(excluded))), "Romance") shouldBe false
        excluded.state shouldBe false
    }

    @Test
    fun `picks from lists and falls back to typing`() {
        val choice = Choice("All", "Drama", "Horror")
        selectGenre(listOf(choice), "horror") shouldBe true
        choice.state shouldBe 2

        val tags = Input("Tags")
        selectGenre(listOf(Input("Author"), tags), "Horror") shouldBe true
        tags.state shouldBe "Horror"
    }

    @Test
    fun `reports sources without the genre`() {
        selectGenre(listOf(Choice("All", "Drama"), Input("Author")), "Horror") shouldBe false
    }
}

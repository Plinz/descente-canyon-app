package fr.descentecanyon.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroPhotoChoiceTest {

    @Test
    fun `the approach photos of a series are skipped for the first one inside the canyon`() {
        val photos = photos("01   approche", "02   départ", "03", "04   la grande vasque", "05")
        assertEquals("04   la grande vasque", HeroPhotoChoice.choose(photos)?.description)
    }

    @Test
    fun `a first photo already inside the canyon stays`() {
        val photos = photos("Première cascade", "Entrée", "Superbe encaissement")
        assertEquals("Première cascade", HeroPhotoChoice.choose(photos)?.description)
    }

    @Test
    fun `without any caption the site's first photo is kept`() {
        val photos = photos(null, "", null)
        assertEquals(photos.first(), HeroPhotoChoice.choose(photos))
    }

    @Test
    fun `without a caption inside the canyon a neutral one beats the parking`() {
        val photos = photos("1   parking", "2", "3")
        assertEquals("2", HeroPhotoChoice.choose(photos)?.description)
    }

    @Test
    fun `the photo chosen by the user wins while it is in the gallery`() {
        val photos = photos("01 approche", "Cascade finale", "Vue")
        assertEquals("Vue", HeroPhotoChoice.choose(photos, chosenUrl = photos[2].url)?.description)
        assertEquals("Cascade finale", HeroPhotoChoice.choose(photos, chosenUrl = "https://example.org/gone.jpg")?.description)
    }

    @Test
    fun `captions are read without accents nor case, words only`() {
        assertTrue(HeroPhotoChoice.score("Accès par la piste") < 0)
        assertTrue(HeroPhotoChoice.score("C35 FINALE") >= 3)
        assertTrue(HeroPhotoChoice.score("Toboggan") >= 3)
        // Whole words only: "planche" is not "plan".
        assertEquals(0, HeroPhotoChoice.score("planche"))
        assertNull(HeroPhotoChoice.choose(emptyList()))
    }

    private fun photos(vararg captions: String?) = captions.mapIndexed { index, caption ->
        CanyonPhoto(id = index + 1L, canyonId = 1, url = "https://example.org/$index.jpg", description = caption)
    }
}

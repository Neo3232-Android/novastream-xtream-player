package com.neo.novastream

import com.neo.novastream.ui.characterFirstName
import com.neo.novastream.ui.characterPillName
import com.neo.novastream.ui.personDisplayName
import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterFirstNameTest {

    @Test
    fun `character pill uses only the first name`() {
        assertEquals("Richard", characterFirstName("Richard Webber"))
        assertEquals("Meredith", characterFirstName("Meredith Grey"))
        assertEquals("Peter", characterFirstName("Peter Parker"))
        assertEquals("MJ", characterFirstName("MJ"))
    }

    @Test
    fun `honorifics and alternate roles do not become the first name`() {
        assertEquals("Meredith", characterFirstName("Dr. Meredith Grey"))
        assertEquals("Margaret", characterFirstName("Dr. Margaret \"Maggie\" Pierce"))
        assertEquals("Peter", characterFirstName("Peter Parker / Spider-Man"))
        assertEquals("Jonah", characterFirstName("J. Jonah Jameson"))
        assertEquals("Doctor", characterFirstName("The Doctor"))
    }

    @Test
    fun `pill keeps full name when it fits one row`() {
        assertEquals(
            "Peter Parker",
            characterPillName("Peter Parker") { true },
        )
        assertEquals(
            "Meredith Grey",
            characterPillName("  Meredith Grey  ") { true },
        )
    }

    @Test
    fun `pill falls back to first name when full name is too long`() {
        assertEquals(
            "Richard",
            characterPillName("Richard Webber") { false },
        )
        assertEquals(
            "Margaret",
            characterPillName("Dr. Margaret \"Maggie\" Pierce") { false },
        )
    }

    @Test
    fun `actor name is at most two names`() {
        assertEquals("James Pickens", personDisplayName("James Pickens Jr."))
        assertEquals("Ellen Pompeo", personDisplayName("Ellen Pompeo"))
        assertEquals("Samuel Jackson", personDisplayName("Samuel L. Jackson"))
        assertEquals(
            "Jean-Claude Van Damme",
            personDisplayName("Jean-Claude Van Damme"),
        )
        assertEquals("Shonda Rhimes", personDisplayName("Shonda Rhimes"))
        assertEquals("Zendaya", personDisplayName("Zendaya"))
    }

    @Test
    fun `quoted and non latin first names stay intact`() {
        assertEquals("Maggie", characterFirstName("\"Maggie\" Pierce"))
        assertEquals("ليلى", characterFirstName("ليلى حسن"))
        assertEquals("", characterFirstName("  "))
    }
}

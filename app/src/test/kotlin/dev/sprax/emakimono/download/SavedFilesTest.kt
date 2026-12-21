package dev.sprax.emakimono.download

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedFilesTest {
    @Test
    fun escapeLikeEscapesWildcardsAndBackslash() {
        assertEquals("\\_1000\\_p\\%\\\\", escapeLike("_1000_p%\\"))
    }

    @Test
    fun escapeLikeLeavesOtherTextUnchanged() {
        assertEquals("abc 123-.png", escapeLike("abc 123-.png"))
    }

    @Test
    fun the_lookup_finds_names_that_start_with_the_id() {
        assertEquals("%123\\_p%", savedPageNameLike(123))
    }
}

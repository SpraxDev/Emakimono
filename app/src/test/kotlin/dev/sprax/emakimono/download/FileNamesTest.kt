package dev.sprax.emakimono.download

import dev.sprax.emakimono.data.settings.FileNaming
import dev.sprax.emakimono.data.settings.FileNaming.ArtistId
import dev.sprax.emakimono.data.settings.FileNaming.ArtistTitle
import dev.sprax.emakimono.data.settings.FileNaming.ArtistIdTitle
import dev.sprax.emakimono.data.settings.FileNaming.Id
import dev.sprax.emakimono.data.settings.FileNaming.IdTitle
import dev.sprax.emakimono.data.settings.FileNaming.Title
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    private val png = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p0.png"

    @Test
    fun the_choices_list_the_artist_folder_ones_first_each_group_id_first_then_title_first_then_id_only() {
        assertEquals(
            listOf("Artist / 123_p0_Title", "Artist / Title_123_p0", "Artist / 123_p0", "123_p0_Title", "Title_123_p0", "123_p0"),
            FileNaming.entries.map { it.label },
        )
    }

    @Test
    fun file_name_ends_in_work_id_page_and_extension() {
        assertEquals("Tea time_1000_p0.png", fileName(ArtistTitle, "Tea time", 1000, 0, 1, png))
        assertEquals("Tea time_1000_p2.jpg", fileName(ArtistTitle, "Tea time", 1000, 2, 1, png.replace(".png", ".jpg")))
    }

    @Test
    fun a_title_that_looks_like_another_works_page_is_not_read_as_one() {
        val titleLast = fileName(IdTitle, "see 123_p5", 999, 0, 1, png)
        val titleFirst = fileName(Title, "123/p5 again", 999, 0, 1, png)
        assertEquals("999_p0_see 123-p5.png", titleLast)
        assertEquals("123-p5 again_999_p0.png", titleFirst)
        assertEquals(null, savedPageMatcher(123)(titleLast))
        assertEquals(null, savedPageMatcher(123)(titleFirst))
        assertEquals(0, savedPageMatcher(999)(titleLast))
        assertEquals(0, savedPageMatcher(999)(titleFirst))
    }

    @Test
    fun bad_characters_become_underscores() {
        assertEquals("a_b_c_1_p0.png", fileName(ArtistTitle, "a/b:c", 1, 0, 1, png))
        assertEquals("a_b_c_d_e_f_g_h_i_j_1_p0.png", fileName(ArtistTitle, "a\\b/c:d*e?f\"g<h>i|j", 1, 0, 1, png))
        assertEquals("a_b_1_p0.png", fileName(ArtistTitle, "a\u0007b", 1, 0, 1, png))
    }

    @Test
    fun dots_and_spaces_at_the_ends_are_trimmed() {
        assertEquals("name_1_p0.png", fileName(ArtistTitle, " .. name. ", 1, 0, 1, png))
    }

    @Test
    fun an_empty_or_unusable_title_is_untitled() {
        for (title in listOf("", "...", "  ")) {
            assertEquals("untitled_1_p0.png", fileName(ArtistTitle, title, 1, 0, 1, png))
        }
    }

    @Test
    fun a_long_title_is_cut_to_180_bytes_without_splitting_an_emoji() {
        assertEquals("a".repeat(180) + "_1_p0.png", fileName(ArtistTitle, "a".repeat(300), 1, 0, 1, png))
        assertEquals("a".repeat(177) + "_1_p0.png", fileName(ArtistTitle, "a".repeat(177) + "\uD83D\uDE00", 1, 0, 1, png))
        assertEquals("a".repeat(176) + "\uD83D\uDE00_1_p0.png", fileName(ArtistTitle, "a".repeat(176) + "\uD83D\uDE00", 1, 0, 1, png))
    }

    @Test
    fun a_long_japanese_title_fits_the_file_name_limit() {
        val name = fileName(ArtistTitle, "あ".repeat(300), 9_999_999_999L, 123, 1, png)
        assertTrue(name.toByteArray().size <= 255)
        assertEquals("あ".repeat(60) + "_9999999999_p123.png", name)
    }

    @Test
    fun an_emoji_only_title_keeps_its_emoji() {
        assertEquals("\uD83D\uDE00_1_p0.png", fileName(ArtistTitle, "\uD83D\uDE00", 1, 0, 1, png))
    }

    @Test
    fun an_artist_folder_is_cut_by_bytes_too() {
        assertEquals("Pictures/Emakimono/" + "あ".repeat(60) + "/", saveFolder(ArtistTitle, "あ".repeat(300), png))
    }

    @Test
    fun separators_and_bidi_controls_become_underscores() {
        assertEquals("a_b_c_d_e_f_1_p0.png", fileName(ArtistTitle, "a\u0085b\u2028c\u2029d\u202Ee\u2067f", 1, 0, 1, png))
        assertEquals("a_b_1_p0.png", fileName(ArtistTitle, "a\u009Fb", 1, 0, 1, png))
    }

    @Test
    fun a_url_without_an_extension_is_a_jpeg() {
        val bare = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p0"
        assertEquals("t_1_p0.jpg", fileName(ArtistTitle, "t", 1, 0, 1, bare))
        assertEquals("image/jpeg", mimeType(bare))
    }

    @Test
    fun artist_folder_is_under_pictures_emakimono() {
        assertEquals("Pictures/Emakimono/Tea artist/", saveFolder(ArtistTitle, "Tea artist", png))
        assertEquals("Pictures/Emakimono/a_b/", saveFolder(ArtistTitle, "a/b", png))
        assertEquals("Pictures/Emakimono/untitled/", saveFolder(ArtistTitle, "..", png))
    }

    @Test
    fun saved_page_reads_the_page_of_this_work_only() {
        assertEquals(3, savedPageMatcher(1000)("Tea time_1000_p3.png"))
        assertNull(savedPageMatcher(100)("Tea time_1000_p3.png"))
        assertEquals(3, savedPageMatcher(1000)("x_1000_p3 (1).png"))
        assertEquals(3, savedPageMatcher(1000)("1000_p3.png"))
        assertNull(savedPageMatcher(1000)("holiday.png"))
        assertEquals(3, savedPageMatcher(1000)("x_1000_p3 (2).png"))
        assertEquals(5, savedPageMatcher(1000)("x_1000_p3_1000_p5.png"))
        assertEquals(7, savedPageMatcher(1000)("x_1000_p7.png"))
    }

    @Test
    fun a_dotdot_title_is_untitled() {
        assertEquals("untitled_1_p0.png", fileName(ArtistTitle, "..", 1, 0, 1, png))
    }

    @Test
    fun mime_type_follows_the_extension() {
        assertEquals("image/png", mimeType(png))
        assertEquals("image/jpeg", mimeType(png.replace(".png", ".jpg")))
        assertEquals("image/gif", mimeType(png.replace(".png", ".gif")))
    }

    @Test
    fun an_animation_is_named_mp4() {
        val animation = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_ugoira0.png"
        assertEquals("Title_1000_p0.mp4", fileName(ArtistTitle, "Title", 1000, 0, 1, animation))
        assertEquals("video/mp4", mimeType(animation))
    }

    @Test
    fun an_animation_is_saved_under_movies_with_the_same_sub_folder() {
        val animation = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/123_ugoira0.jpg"
        assertEquals(
            listOf(
                "Movies/Emakimono/Tea artist/", "Movies/Emakimono/Tea artist/", "Movies/Emakimono/Tea artist/",
                "Movies/Emakimono/", "Movies/Emakimono/", "Movies/Emakimono/",
            ),
            FileNaming.entries.map { saveFolder(it, "Tea artist", animation) },
        )
    }

    @Test
    fun saved_videos_are_looked_for_under_movies_and_images_under_pictures() {
        assertEquals("Movies/Emakimono/%", savedFolder(video = true))
        assertEquals("Pictures/Emakimono/%", savedFolder(video = false))
    }

    @Test
    fun the_saved_page_matcher_accepts_mp4() {
        assertEquals(0, savedPageMatcher(1000)("Title_1000_p0.mp4"))
    }

    @Test
    fun each_preset_names_the_file_and_its_folder() {
        val jpg = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/123_p0.jpg"
        assertEquals("Pictures/Emakimono/Tea artist/", saveFolder(ArtistTitle, "Tea artist", png))
        assertEquals("Tea time_123_p0.jpg", fileName(ArtistTitle, "Tea time", 123, 0, 1, jpg))
        assertEquals("Pictures/Emakimono/Tea artist/", saveFolder(ArtistId, "Tea artist", png))
        assertEquals("123_p0.jpg", fileName(ArtistId, "Tea time", 123, 0, 1, jpg))
        assertEquals("Pictures/Emakimono/", saveFolder(Title, "Tea artist", png))
        assertEquals("Tea time_123_p0.jpg", fileName(Title, "Tea time", 123, 0, 1, jpg))
        assertEquals("Pictures/Emakimono/", saveFolder(Id, "Tea artist", png))
        assertEquals("123_p0.jpg", fileName(Id, "Tea time", 123, 0, 1, jpg))
    }

    @Test
    fun an_animation_is_mp4_under_every_preset() {
        val animation = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/123_ugoira0.jpg"
        assertEquals(
            listOf("123_p0_Title.mp4", "Title_123_p0.mp4", "123_p0.mp4", "123_p0_Title.mp4", "Title_123_p0.mp4", "123_p0.mp4"),
            FileNaming.entries.map { fileName(it, "Title", 123, 0, 1, animation) },
        )
    }

    @Test
    fun the_matcher_recognises_every_preset_s_names_and_no_other_work() {
        val pageOf = savedPageMatcher(123)
        assertEquals(0, pageOf("123_p0.jpg"))
        assertEquals(4, pageOf("title_123_p4.png"))
        assertEquals(0, pageOf("123_p0 (1).jpg"))
        assertNull(pageOf("9123_p0.jpg"))
        assertNull(pageOf("123_p0x.jpg"))
    }

    @Test
    fun the_id_first_presets_put_id_and_page_before_the_title() {
        val jpg = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/123_p0.jpg"
        assertEquals("123_p0_Tea time.jpg", fileName(IdTitle, "Tea time", 123, 0, 1, jpg))
        assertEquals("123_p2_Tea time.png", fileName(ArtistIdTitle, "Tea time", 123, 2, 1, png))
        assertEquals("Pictures/Emakimono/", saveFolder(IdTitle, "Tea artist", png))
        assertEquals("Pictures/Emakimono/Tea artist/", saveFolder(ArtistIdTitle, "Tea artist", png))
    }

    @Test
    fun the_id_first_presets_clean_the_title() {
        assertEquals("1_p0_a_b_c.png", fileName(IdTitle, "a/b:c", 1, 0, 1, png))
        assertEquals("1_p0_untitled.png", fileName(ArtistIdTitle, "", 1, 0, 1, png))
        assertEquals("1_p0_name.png", fileName(IdTitle, " .. name. ", 1, 0, 1, png))
    }

    @Test
    fun files_of_every_preset_are_recognised_whichever_is_selected() {
        val pageOf = savedPageMatcher(123)
        for (naming in FileNaming.entries) {
            assertEquals(naming.name, 3, pageOf(fileName(naming, "Tea time", 123, 3, 1, png)))
            assertEquals(naming.name, 3, pageOf(fileName(naming, "Tea time", 123, 3, 1, png).replace(".png", " (1).png")))
        }
    }

    @Test
    fun work_12_does_not_claim_files_of_work_123_or_312() {
        val pageOf = savedPageMatcher(12)
        for (naming in FileNaming.entries) {
            for (other in listOf(123L, 312L)) {
                assertNull("$naming $other", pageOf(fileName(naming, "Tea time", other, 0, 1, png)))
                assertNull("$naming $other", pageOf(fileName(naming, "12", other, 0, 1, png)))
            }
        }
    }

    @Test
    fun page_numbers_are_padded_to_the_width_of_the_last_page() {
        assertEquals("Tea time_123_p00.png", fileName(ArtistTitle, "Tea time", 123, 0, 12, png))
        assertEquals("123_p11_Tea time.png", fileName(IdTitle, "Tea time", 123, 11, 12, png))
        assertEquals("123_p0.png", fileName(Id, "Tea time", 123, 0, 1, png))
        assertEquals("123_p9.png", fileName(Id, "Tea time", 123, 9, 10, png))
        assertEquals("123_p010.png", fileName(ArtistId, "Tea time", 123, 10, 101, png))
    }

    @Test
    fun padded_and_unpadded_names_of_a_page_are_the_same_page() {
        val pageOf = savedPageMatcher(123)
        assertEquals(3, pageOf("Tea time_123_p3.png"))
        assertEquals(3, pageOf("Tea time_123_p03.png"))
        assertEquals(3, pageOf("123_p03_Tea time.png"))
        assertEquals(30, pageOf("Tea time_123_p30.png"))
        assertEquals(30, pageOf("123_p30_Tea time.png"))
    }
}

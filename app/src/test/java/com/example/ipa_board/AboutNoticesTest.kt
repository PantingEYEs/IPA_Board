package com.example.ipa_board

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.charset.CharacterCodingException

class AboutNoticesTest {
    private val assets = File("src/main/assets")
    private fun paths(group: String) = AboutNotices.groups.getValue(group)

    @Test fun installedVersionUsesRealMetadataAndToleratesUnavailablePackage() {
        assertEquals("2.3-rc", installedVersion { "2.3-rc" })
        assertNull(installedVersion { null })
        assertNull(installedVersion { "" })
        assertNull(installedVersion { "  " })
        assertNull(installedVersion { throw SecurityException() })
    }

    @Test fun independentProjectsHaveSeparateNoticeGroups() {
        val cases = mapOf(
            "Rime" to "librime-LICENSE.txt",
            "OpenCC" to "OpenCC-1.4.2-LICENSE.txt",
            "LatinIME" to "LatinIME-Apache-2.0.txt",
            "English dictionary" to "English-dictionary-source.txt",
            "ONNX Runtime" to "ONNX-Runtime-MIT.txt",
            "ONNX Runtime Extensions" to "ONNX-Runtime-Extensions-0.13.0-ThirdPartyNotices.txt",
            "SentencePiece" to "SentencePiece-Apache-2.0.txt"
        )
        for ((project, notice) in cases) {
            assertTrue(project, paths(project).any { it.substringAfterLast('/') == notice })
        }
    }

    @Test fun allBundledNoticesAreReachableExactlyOnceAndCanBeReadLosslessly() {
        val expected = File(assets, "licenses").walkTopDown().filter { it.isFile }
            .map { it.relativeTo(assets).invariantSeparatorsPath }.toSet() +
            setOf("emoji/LICENSE.txt", "emoji/metadata.json", "engines/ipa/bundled/client.json",
                "engines/ipa/bundled/lexicon.manifest.json")
        val indexed = AboutNotices.groups.keys.flatMap(::paths)
        assertEquals(expected, indexed.toSet())
        assertEquals(expected.size, indexed.size)
        for (path in indexed) {
            val bytes = File(assets, path).readBytes()
            val pages = AboutNotices.pages(path, bytes)
            assertTrue(path, pages.isNotEmpty())
            val joined = pages.joinToString("")
            if (path.endsWith("0.13.0-ThirdPartyNotices.txt")) {
                assertTrue(joined.contains("Battré"))
                assertArrayEquals(path, bytes, joined.toByteArray(Charsets.ISO_8859_1))
            } else assertArrayEquals(path, bytes, joined.toByteArray())
        }
    }

    @Test fun paginationPreservesLongLinesAndNeverSplitsSurrogatePairs() {
        val text = "x".repeat(8191) + "🦊" + "abc\n".repeat(5000)
        val pages = AboutNotices.pages("test", text.toByteArray())
        assertTrue(pages.size > 1)
        assertTrue(pages.none { it.last().isHighSurrogate() || it.first().isLowSurrogate() })
        assertEquals(text, pages.joinToString(""))
    }

    @Test fun corruptDocumentDoesNotChangeDecodingOfOtherDocuments() {
        assertThrows(CharacterCodingException::class.java) {
            AboutNotices.pages("other.txt", byteArrayOf(0xe9.toByte()))
        }
        assertTrue(AboutNotices.pages("empty", byteArrayOf()).isEmpty())
        val path = paths("Unicode Emoji").first { it.endsWith("LICENSE.txt") }
        assertTrue(AboutNotices.pages(path, File(assets, path).readBytes()).isNotEmpty())
        assertTrue(AboutNotices.load("missing") { throw IOException() }.isEmpty())
        assertTrue(AboutNotices.load("bad") { byteArrayOf(0xe9.toByte()) }.isEmpty())
        assertEquals(listOf("ok"), AboutNotices.load("next") { "ok".toByteArray() })
    }

    @Test fun linksGoToAuthorProfileAndProjectReleases() {
        assertEquals("https://github.com/PantingEYEs", AboutLink.PROFILE.url)
        assertEquals("https://github.com/PantingEYEs/IPA_Board/releases", AboutLink.FEEDBACK.url)
    }
}

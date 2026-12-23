package com.example.ipa_board

import java.io.IOException

internal enum class AboutLink(val url: String) {
    PROFILE("https://github.com/PantingEYEs"),
    FEEDBACK("https://github.com/PantingEYEs/IPA_Board/releases")
}

internal fun installedVersion(read: () -> String?): String? = try {
    read()?.takeIf { it.isNotBlank() }
} catch (_: Exception) {
    null
}

/** Only bundled, public documents are indexed. No runtime engine files or user data. */
internal object AboutNotices {
    const val IPA = "IPA Engine"
    const val CLIENT = "engines/ipa/bundled/client.json"
    private const val LEGACY = "licenses/onnx-extensions/ONNX-Runtime-Extensions-0.13.0-ThirdPartyNotices.txt"
    private const val PAGE_SIZE = 8192

    // Group by project, even when one build supplies several projects’ notices.
    // The asset coverage test catches added, renamed or duplicate documents.
    val groups: Map<String, List<String>> = linkedMapOf(
        "Sources" to listOf(
            "licenses/README.md",
            "licenses/rime-upstream/artifacts.json",
            "licenses/rime-upstream/resource-sources.lock.json",
            "licenses/rime-upstream/sources.lock.json"
        ),
        IPA to listOf(
            "licenses/IPA-Engine-THIRD_PARTY_NOTICES.json",
            CLIENT,
            "engines/ipa/bundled/lexicon.manifest.json"
        ),
        "Rime" to listOf(
            "licenses/rime-upstream/Rime/native/librime-LICENSE.txt",
            "licenses/rime-upstream/Rime/README.md",
            "licenses/rime-upstream/Rime/native-sources.json",
            "licenses/rime-upstream/Rime/resources/README.md",
            "licenses/rime-upstream/Rime/resources/CC-BY-SA-3.0.txt",
            "licenses/rime-upstream/Rime/resources/GPL-3.0.txt"
        ),
        "OpenCC" to listOf(
            "licenses/rime-upstream/OpenCC/OpenCC-1.4.2-LICENSE.txt",
            "licenses/rime-upstream/OpenCC/README.md",
            "licenses/rime-upstream/OpenCC/sources.json"
        ),
        "Mozc" to listOf(
            "licenses/mozc/THIRD_PARTY_NOTICES.md",
            "licenses/mozc/licenses/Mozc-LICENSE.txt",
            "licenses/mozc/licenses/Mozc-engine-and-data-NOTICES.txt",
            "licenses/mozc/licenses/README.md",
            "licenses/mozc/licenses/reference/mozc-credits-en.html",
            "licenses/mozc/licenses/reference/mozc-dictionary-oss-README.txt",
            "licenses/mozc/licenses/evidence/README.md",
            "licenses/mozc/licenses/evidence/SHA256SUMS",
            "licenses/mozc/licenses/evidence/arm64-v8a-distribution-elf-dynamic.txt",
            "licenses/mozc/licenses/evidence/arm64-v8a-elf-dynamic.txt",
            "licenses/mozc/licenses/evidence/arm64-v8a-link-driver-expanded.json",
            "licenses/mozc/licenses/evidence/arm64-v8a-link.params",
            "licenses/mozc/licenses/evidence/dependency-audit.json",
            "licenses/mozc/licenses/evidence/module-lock-runtime-records.json",
            "licenses/mozc/licenses/evidence/x86_64-distribution-elf-dynamic.txt",
            "licenses/mozc/licenses/evidence/x86_64-elf-dynamic.txt",
            "licenses/mozc/licenses/evidence/x86_64-link-driver-expanded.json",
            "licenses/mozc/licenses/evidence/x86_64-link.params",
            "licenses/mozc/licenses/sources.json",
            "licenses/mozc/sources.lock.json"
        ),
        "LatinIME" to listOf(
            "licenses/LatinIME-Apache-2.0.txt",
            "licenses/latinime-upstream/bridge-api-review.json",
            "licenses/latinime-upstream/native-files.json",
            "licenses/latinime-upstream/README.md",
            "licenses/latinime-upstream/SOURCE.txt",
            "licenses/latinime-upstream/artifacts.json",
            "licenses/latinime-upstream/sources.json",
            "licenses/latinime-upstream/sources.lock.json"
        ),
        "English dictionary" to listOf(
            "licenses/English-dictionary-source.txt",
            "licenses/latinime-upstream/dictionary-sources.lock.json",
            "licenses/latinime-upstream/dictionary/main_en_US.source"
        ),
        "HeliBoard" to listOf(
            "licenses/HeliBoard-GPL-3.0.txt",
            "licenses/latinime-upstream/dictionary/HeliBoard-GPL-3.0.txt",
            "licenses/latinime-upstream/native/HeliBoard-Apache-2.0.txt"
        ),
        "OpenBoard" to listOf("licenses/latinime-upstream/dictionary/OpenBoard-GPL-3.0.txt"),
        "Multilingual E5" to listOf(
            "licenses/E5-source.txt",
            "licenses/E5-MIT.txt"
        ),
        "ONNX Runtime" to listOf(
            "licenses/ONNX-Runtime-MIT.txt",
            "licenses/ONNX-Runtime-ThirdPartyNotices.txt",
            "licenses/onnx-extensions/ONNX-Runtime-1.23.2-MIT.txt",
            "licenses/onnx-extensions/ONNX-Runtime-1.23.2-Float16-Notice.txt"
        ),
        "ONNX Runtime Extensions" to listOf(
            "licenses/onnx-extensions/ONNX-Runtime-Extensions-0.13.0-MIT.txt",
            LEGACY,
            "licenses/onnx-extensions/README.md",
            "licenses/onnx-extensions/SOURCE.txt",
            "licenses/onnx-extensions/sources.json"
        ),
        "SentencePiece" to listOf(
            "licenses/SentencePiece-Apache-2.0.txt",
            "licenses/onnx-extensions/SentencePiece-0.1.96-LICENSE.txt"
        ),
        "Unicode Unihan" to listOf(
            "licenses/Unicode-Unihan-LICENSE.txt"
        ),
        "Unicode Emoji" to listOf(
            "emoji/metadata.json",
            "emoji/LICENSE.txt"
        ),
        "Abseil" to listOf(
            "licenses/mozc/licenses/Abseil-20260107.1-AUTHORS.txt",
            "licenses/mozc/licenses/Abseil-20260107.1-LICENSE.txt",
            "licenses/mozc/licenses/evidence/abseil-cpp-resolved-MODULE.bazel.txt",
            "licenses/onnx-extensions/SentencePiece-0.1.96-bundled-Abseil-LICENSE.txt"
        ),
        "Android NDK" to listOf(
            "licenses/latinime-upstream/toolchain/NDK-r29-NOTICE.txt",
            "licenses/latinime-upstream/toolchain/NDK-r29-NOTICE.toolchain.txt",
            "licenses/mozc/licenses/NDK-r29-NOTICE.txt",
            "licenses/mozc/licenses/NDK-r29-NOTICE.toolchain.txt",
            "licenses/mozc/licenses/reference/ndk-r29-source.properties",
            "licenses/onnx-extensions/NDK-r29-NOTICE.txt",
            "licenses/onnx-extensions/NDK-r29-NOTICE.toolchain.txt",
            "licenses/onnx-extensions/reference/ndk-r29-source.properties",
            "licenses/rime-upstream/OpenCC/NDK-r29-NOTICE.txt",
            "licenses/rime-upstream/OpenCC/NDK-r29-NOTICE.toolchain.txt"
        ),
        "Boost" to listOf("licenses/rime-upstream/Rime/native/Boost-LICENSE_1_0.txt"),
        "Darts" to listOf("licenses/rime-upstream/Rime/native/librime-Darts-COPYING.txt"),
        "Darts-clone" to listOf(
            "licenses/rime-upstream/OpenCC/Darts-clone-COPYING.md",
            "licenses/onnx-extensions/SentencePiece-0.1.96-Darts-clone-LICENSE.txt"
        ),
        "Dragonbox" to listOf("licenses/rime-upstream/Rime/native/yaml-cpp-Dragonbox-NOTICE.txt"),
        "GoogleTest" to listOf("licenses/rime-upstream/OpenCC/GoogleTest-1.15.0-LICENSE.txt"),
        "GSL" to listOf("licenses/onnx-extensions/GSL-4.0.0-LICENSE.txt"),
        "Japanese Usage Dictionary" to listOf("licenses/mozc/licenses/Japanese-Usage-Dictionary-2025-01-25-LICENSE.txt"),
        "LevelDB" to listOf(
            "licenses/rime-upstream/Rime/native/LevelDB-AUTHORS.txt",
            "licenses/rime-upstream/Rime/native/LevelDB-LICENSE.txt"
        ),
        "Marisa" to listOf("licenses/rime-upstream/OpenCC/Marisa-0.3.1-COPYING.md"),
        "Protobuf" to listOf(
            "licenses/mozc/licenses/Protobuf-34.1-LICENSE.txt",
            "licenses/mozc/licenses/evidence/protobuf-resolved-MODULE.bazel.txt",
            "licenses/onnx-extensions/Protobuf-21.12-LICENSE.txt"
        ),
        "RapidJSON" to listOf("licenses/rime-upstream/OpenCC/RapidJSON-1.1.0-license.txt"),
        "Rime Bopomofo" to listOf("licenses/rime-upstream/Rime/resources/bopomofo-LICENSE.txt"),
        "Rime Essay" to listOf("licenses/rime-upstream/Rime/resources/essay-LICENSE.txt"),
        "Rime Luna" to listOf("licenses/rime-upstream/Rime/resources/luna-LICENSE.txt"),
        "Rime OpenCC compatibility" to listOf("licenses/rime-upstream/Rime/resources/opencc-compat-LICENSE.txt"),
        "Rime Prelude" to listOf("licenses/rime-upstream/Rime/resources/prelude-LICENSE.txt"),
        "Rime Stroke" to listOf("licenses/rime-upstream/Rime/resources/stroke-LICENSE.txt"),
        "Rime Terra" to listOf("licenses/rime-upstream/Rime/resources/terra-LICENSE.txt"),
        "utf8cpp" to listOf(
            "licenses/rime-upstream/Rime/native/UTF8-checked-NOTICE.txt",
            "licenses/rime-upstream/Rime/native/UTF8-core-NOTICE.txt",
            "licenses/rime-upstream/Rime/native/UTF8-cpp17-NOTICE.txt",
            "licenses/rime-upstream/Rime/native/UTF8-h-NOTICE.txt",
            "licenses/rime-upstream/Rime/native/UTF8-unchecked-NOTICE.txt"
        ),
        "utf8_range" to listOf("licenses/mozc/licenses/Protobuf-34.1-utf8_range-LICENSE.txt"),
        "X11" to listOf(
            "licenses/rime-upstream/Rime/native/X11-keysym-NOTICE.txt",
            "licenses/rime-upstream/Rime/native/X11-keysymdef-NOTICE.txt"
        ),
        "yaml-cpp" to listOf("licenses/rime-upstream/Rime/native/yaml-cpp-LICENSE.txt"),
        "zlib" to listOf(
            "licenses/mozc/licenses/zlib-1.3.1-LICENSE.txt",
            "licenses/mozc/licenses/evidence/zlib-resolved-MODULE.bazel.txt"
        ),
    )

    fun load(path: String, read: (String) -> ByteArray): List<String> = try {
        pages(path, read(path))
    } catch (_: IOException) {
        emptyList()
    }

    fun pages(path: String, bytes: ByteArray): List<String> {
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (e: java.nio.charset.CharacterCodingException) {
            // This original upstream notice uses a single Latin-1 é. Never rewrite the file.
            if (path != LEGACY) throw e
            bytes.toString(Charsets.ISO_8859_1)
        }
        val pages = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + PAGE_SIZE, text.length)
            if (end < text.length) {
                val line = text.lastIndexOf('\n', end - 1)
                if (line >= start + PAGE_SIZE / 2) end = line + 1
                else if (text[end - 1].isHighSurrogate()) end--
            }
            pages.add(text.substring(start, end))
            start = end
        }
        return pages
    }
}

package com.hereliesaz.infiniteprompts

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest

class ModelStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val parts = listOf("alpha".toByteArray(), "bravo!".toByteArray(), "c".toByteArray())
    private val whole = parts.reduce { a, b -> a + b }
    private val entry = ModelManifest.Entry(
        "dir/file.bin", whole.size.toLong(), sha(whole),
        parts.mapIndexed { i, p -> ModelManifest.Chunk("%04d.part".format(i), p.size.toLong(), sha(p)) },
    )

    private fun served(vararg override: Pair<Int, ByteArray>, requests: MutableList<String> = mutableListOf()): (String) -> java.io.InputStream = { url ->
        requests += url
        val index = url.substringAfterLast('/').substringBefore('.').toInt()
        ByteArrayInputStream(override.toMap()[index] ?: parts[index])
    }

    @Test fun assemblesVerifiedChunksInOrder() {
        val store = ModelStore(temp.root, served())
        store.installEntries(listOf(entry)) {}
        assertArrayEquals(whole, java.io.File(temp.root, "${ModelManifest.MODEL_ID}/dir/file.bin").readBytes())
    }

    @Test fun aCorruptChunkLeavesNoOutput() {
        val store = ModelStore(temp.root, served(1 to "BRAVO!".toByteArray()))
        assertThrows(IOException::class.java) { store.installEntries(listOf(entry)) {} }
        assertFalse(java.io.File(temp.root, "${ModelManifest.MODEL_ID}/dir/file.bin").exists())
        assertFalse(store.installed())
    }

    @Test fun anOverlongChunkIsRejected() {
        val store = ModelStore(temp.root, served(0 to "alphaEXTRA".toByteArray()))
        assertThrows(IOException::class.java) { store.installEntries(listOf(entry)) {} }
    }

    @Test fun resumesAtTheFirstUnfinishedChunkAndStillVerifiesTheWholeFile() {
        val dir = java.io.File(temp.root, "${ModelManifest.MODEL_ID}/dir").apply { mkdirs() }
        java.io.File(dir, "file.bin.part").writeBytes(parts[0] + "brav".toByteArray()) // chunk 0 done, chunk 1 torn
        val requests = mutableListOf<String>()
        ModelStore(temp.root, served(requests = requests)).installEntries(listOf(entry)) {}
        assertEquals(listOf("0001.part", "0002.part"), requests.map { it.substringAfterLast('/') })
        assertArrayEquals(whole, java.io.File(dir, "file.bin").readBytes())
    }

    @Test fun aTamperedResumePrefixRestartsFromTheFirstChunk() {
        val dir = java.io.File(temp.root, "${ModelManifest.MODEL_ID}/dir").apply { mkdirs() }
        java.io.File(dir, "file.bin.part").writeBytes("ALPHA".toByteArray()) // same length as chunk 0, wrong bytes
        val requests = mutableListOf<String>()
        ModelStore(temp.root, served(requests = requests)).installEntries(listOf(entry)) {}
        assertEquals(listOf("0000.part", "0001.part", "0002.part"), requests.map { it.substringAfterLast('/') })
        assertArrayEquals(whole, java.io.File(dir, "file.bin").readBytes())
    }

    @Test fun anotherRevisionIsNotInstalled() {
        val store = ModelStore(temp.root, served())
        store.installEntries(listOf(entry)) {}
        assertTrue(store.installed())
        temp.root.walk().filter { it.isFile && it.readText().trim() == ModelManifest.REVISION }.forEach { it.writeText("older") }
        assertFalse(store.installed())
    }
}

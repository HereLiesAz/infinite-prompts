package com.hereliesaz.infiniteprompts.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppFilesTest {
    private fun temp() = Files.createTempDirectory("ip-desktop").toFile()

    @Test fun dataDirsFollowEachOperatingSystem() {
        assertEquals(File("C:/Users/a/AppData/Roaming/InfinitePrompts"), AppDirs.dataDir("Windows 11", mapOf("APPDATA" to "C:/Users/a/AppData/Roaming"), "C:/Users/a"))
        assertEquals(File("C:/Users/a/AppData/Roaming/InfinitePrompts"), AppDirs.dataDir("Windows 11", emptyMap(), "C:/Users/a"))
        assertEquals(File("/Users/a/Library/Application Support/InfinitePrompts"), AppDirs.dataDir("Mac OS X", emptyMap(), "/Users/a"))
        assertEquals(File("/home/a/.local/share/infinite-prompts"), AppDirs.dataDir("Linux", emptyMap(), "/home/a"))
        assertEquals(File("/x/infinite-prompts"), AppDirs.dataDir("Linux", mapOf("XDG_DATA_HOME" to "/x"), "/home/a"))
    }

    @Test fun preferencesSurviveARestart() {
        val f = File(temp(), "state/prefs.json")
        FilePreferencesStore(f).apply { put("otherwise.kept", "[\"a\"]"); put("otherwise.mode", "pattern") }
        val again = FilePreferencesStore(f)
        assertEquals("[\"a\"]", again.get("otherwise.kept"))
        assertEquals("pattern", again.get("otherwise.mode"))
        assertNull(again.get("missing"))
        assertFalse(File(f.path + ".tmp").exists())
    }

    @Test fun anUnreadableFileIsKeptAsBadAndTheAppStartsEmpty() {
        val dir = temp(); val f = File(dir, "prefs.json"); f.writeText("{not json")
        val store = FilePreferencesStore(f)
        assertNull(store.get("anything"))
        assertTrue(File(dir, "prefs.json.bad").isFile)
        store.put("k", "v")
        assertEquals("v", FilePreferencesStore(f).get("k"))
    }

    @Test fun onlyAuthorizedHttpsImagesAreSaved() {
        assertTrue(DownloadPolicy.accept(true, "https://cdn.example/a", "image/png", "a.png"))
        assertTrue(DownloadPolicy.accept(true, "blob:https://www.midjourney.com/1-2", "image/png", "a.png"))
        assertFalse(DownloadPolicy.accept(true, "https://cdn.example/a", "image/png", "x.exe"), "image type with an executable name")
        assertFalse(DownloadPolicy.accept(true, "https://cdn.example/a", "application/octet-stream", "a.png"), "image name with a non-image type")
        assertFalse(DownloadPolicy.accept(true, "blob:http://x/1", "image/png", "a.png"))
        assertTrue(DownloadPolicy.accept(true, "https://cdn.example/a", null, "a.WEBP"))
        assertFalse(DownloadPolicy.accept(false, "https://cdn.example/a", "image/png", "a.png"), "not authorized")
        assertFalse(DownloadPolicy.accept(true, "http://cdn.example/a", "image/png", "a.png"), "not https")
        assertFalse(DownloadPolicy.accept(true, "https://cdn.example/a", "application/zip", "a.zip"), "not an image")
    }

    @Test fun savedNamesCannotEscapeOrCollide() {
        assertEquals("passwd", DownloadPolicy.safeName("../../etc/passwd"))
        assertEquals("a_b.png", DownloadPolicy.safeName("a:b.png"))
        assertEquals("image", DownloadPolicy.safeName("..."))
        assertEquals("x.png", DownloadPolicy.safeName("C:\\Users\\a\\x.png"))
        assertEquals("image.png", DownloadPolicy.safeName("NUL.png"))
        assertEquals("a.png", DownloadPolicy.safeName("a.png. "))
        val dir = temp()
        File(dir, "a.png").writeText("1")
        assertEquals(File(dir, "a (1).png"), DownloadPolicy.uniqueFile(dir, "a.png"))
        File(dir, "a (1).png").writeText("1")
        assertEquals(File(dir, "a (2).png"), DownloadPolicy.uniqueFile(dir, "a.png"))
        assertEquals(File(dir, "b"), DownloadPolicy.uniqueFile(dir, "b"))
    }

    @Test fun originsAreHttpsDefaultPortNoUserinfo() {
        assertEquals("https://chatgpt.com", originOf("https://chatgpt.com/c/1?x=1"))
        assertEquals("https://chatgpt.com", originOf("https://ChatGPT.com:443/"))
        assertNull(originOf("https://chatgpt.com:8443/"))
        assertNull(originOf("https://chatgpt.com@evil.example/"))
        assertNull(originOf("http://chatgpt.com/"))
        assertNull(originOf(null))
    }

    @Test fun downloadRecordIdsDoNotRepeatAcrossLaunches() {
        val ids = List(1000) { DownloadPolicy.newRecordId() }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it.startsWith("dl-") })
    }

    @Test fun aDownloadStillInProgressKeepsItsName() {
        val dir = java.nio.file.Files.createTempDirectory("dl").toFile()
        val first = DownloadPolicy.uniqueFile(dir, "a.png")
        assertEquals("a (1).png", DownloadPolicy.uniqueFile(dir, "a.png", setOf(first)).name)
    }
}

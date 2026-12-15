package com.hereliesaz.infiniteprompts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Independent origin and link fixtures; no network or provider credentials are used. */
class BookmarkIconsTest {
    @Test fun originDropsPathAndQueryAndRejectsCredentialsOrInsecureUrls() {
        assertEquals("https://gemini.google.com", BookmarkIcons.origin("https://gemini.google.com/app?token=private#fragment"))
        assertEquals("https://example.com", BookmarkIcons.origin("https://EXAMPLE.com:443/path"))
        assertNull(BookmarkIcons.origin("https://user:secret@example.com/"))
        assertNull(BookmarkIcons.origin("https://example.com:8443/"))
        assertNull(BookmarkIcons.origin("http://example.com/"))
    }

    @Test fun declaredLinksAreSameOriginAndIgnoreUnrelatedResources() {
        val html = """<link href='/brand.png' REL='shortcut icon'>
            <link rel="stylesheet" href="/wrong.css">
            <link rel=icon href="https://unrelated.example/favicon.png">
            <link rel="apple-touch-icon" href="/touch.png">
            <link rel="icon" href="/brand.png">"""
        assertEquals(listOf("https://example.com/brand.png", "https://example.com/touch.png"),
            BookmarkIcons.declaredIcons("https://example.com", html))
        assertNull(BookmarkIcons.iconUrl("https://example.com", "//unrelated.example/evil.png"))
        assertNull(BookmarkIcons.iconUrl("https://example.com", "http://example.com/icon.png"))
    }
}

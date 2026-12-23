package com.messengerviewer.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZipPathsTest {
    @Test fun keepsNormalEntries() {
        assertEquals("chat/a.txt", ZipPaths.safeEntryPath("chat/a.txt"))
        assertEquals("chat/a.txt", ZipPaths.safeEntryPath("/chat//./a.txt"))
        assertEquals("chat/a.txt", ZipPaths.safeEntryPath("chat\\a.txt"))
    }

    @Test fun dropsUnsafeAndJunkEntries() {
        assertNull(ZipPaths.safeEntryPath("../evil.txt"))
        assertNull(ZipPaths.safeEntryPath("chat/../../evil.txt"))
        assertNull(ZipPaths.safeEntryPath("__MACOSX/chat/._a.txt"))
        assertNull(ZipPaths.safeEntryPath("chat/.DS_Store"))
        assertNull(ZipPaths.safeEntryPath("/"))
        assertNull(ZipPaths.safeEntryPath(""))
    }

    @Test fun importNameDropsZipExtension() {
        assertEquals("export-part-1", ZipPaths.importName("export-part-1.zip"))
        assertEquals("Chat", ZipPaths.importName("Chat.ZIP"))
        assertEquals("archive.bin", ZipPaths.importName("archive.bin"))
    }

    @Test fun bestFolderHoldsTheMostMatches() {
        val files = listOf("top/readme.txt", "top/chats/a.txt", "top/chats/b.txt", "top/chats/a.jpg", "top/other/c.txt")
        assertEquals("top/chats", ZipPaths.bestFolder(files) { it.endsWith(".txt") })
    }

    @Test fun bestFolderPrefersTheShallowestOnATie() {
        val files = listOf("a.txt", "deep/b.txt")
        assertEquals("", ZipPaths.bestFolder(files) { it.endsWith(".txt") })
        assertEquals("x", ZipPaths.bestFolder(listOf("x/y/a.txt", "x/b.txt")) { it.endsWith(".txt") })
    }

    @Test fun bestFolderIsNullWithoutMatches() {
        assertNull(ZipPaths.bestFolder(listOf("a.jpg")) { it.endsWith(".txt") })
    }

    @Test fun matchingFilesAreSorted() {
        assertEquals(listOf("a/x.json", "b/y.json"),
            ZipPaths.matchingFiles(listOf("b/y.json", "a/x.json", "a/z.jpg")) { it.endsWith(".json") })
    }

    @Test fun threadLabelsShowSectionAndFolder() {
        assertEquals("inbox / friend_123", ZipPaths.threadLabel("your_instagram_activity/messages/inbox/friend_123"))
        assertEquals("friend_123", ZipPaths.threadLabel("friend_123"))
        assertEquals("(top folder)", ZipPaths.threadLabel(""))
    }
}

package com.messengerviewer.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportPathsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun resolvesDocumentsInsideTheRoot() {
        val root = temp.newFolder("imports")
        assertNotNull(ImportPaths.resolve(root, "ab12cd34/Export/photos/a.jpg"))
    }

    @Test fun refusesPathsThatLeaveTheRoot() {
        val root = temp.newFolder("imports")
        assertNull(ImportPaths.resolve(root, "../secret"))
        assertNull(ImportPaths.resolve(root, "ab12cd34/../../secret"))
        assertNull(ImportPaths.resolve(root, "ab12cd34//a"))
        assertNull(ImportPaths.resolve(root, ""))
        assertNull(ImportPaths.resolve(root, "./a"))
    }

    @Test fun childDocumentsMustSitUnderTheParent() {
        assertTrue(ImportPaths.isChild("id/Export", "id/Export"))
        assertTrue(ImportPaths.isChild("id/Export", "id/Export/a.json"))
        assertFalse(ImportPaths.isChild("id/Export", "id/Export2/a.json"))
        assertFalse(ImportPaths.isChild("id/Export", "other/Export/a.json"))
    }

    @Test fun duplicateNamesGetANumberBeforeTheExtension() {
        assertEquals("a.jpg", ImportPaths.uniqueName("a.jpg", emptySet()))
        assertEquals("a (1).jpg", ImportPaths.uniqueName("a.jpg", setOf("a.jpg")))
        assertEquals("a (2).jpg", ImportPaths.uniqueName("a.jpg", setOf("a.jpg", "a (1).jpg")))
        assertEquals("notes (1)", ImportPaths.uniqueName("notes", setOf("notes")))
    }

    @Test fun unsafeNamesAreCleaned() {
        assertEquals("a_b", ImportPaths.uniqueName("a/b", emptySet()))
        assertEquals("Archive", ImportPaths.uniqueName("..", emptySet()))
        assertEquals("Archive", ImportPaths.uniqueName("  ", emptySet()))
        assertEquals(".hidden", ImportPaths.uniqueName(".hidden", emptySet()))
    }
}

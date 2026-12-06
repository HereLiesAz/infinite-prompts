package com.hereliesaz.creativity

import kotlin.test.*

class ConceptRowsTest {
    private fun fail(text: String): String = assertFailsWith<IllegalArgumentException> { ConceptRows.parse(text) }.message.orEmpty()

    @Test fun skipsCommentsAndBlankLinesAndKeepsRows() {
        val rows = ConceptRows.parse("# header\n\nt\tPROBLEM_TENSION\tsoftware\tqueue\nqueue\tMECHANISM_BRIDGE\t\t\n")
        assertEquals(listOf("t\tPROBLEM_TENSION\tsoftware\tqueue", "queue\tMECHANISM_BRIDGE\t\t"), rows)
    }

    @Test fun errorsNameTheLineAndTheProblem() {
        assertTrue("line 1" in fail("a\tPROBLEM_TENSION\tx"))
        assertTrue("role must be one of" in fail("a\tNOPE\tx\t"))
        assertTrue("duplicate id \"a\"" in fail("a\tDOMAIN_VEHICLE\tx\t\na\tDOMAIN_VEHICLE\ty\t"))
        assertTrue("bridge \"queue\" has no MECHANISM_BRIDGE row" in fail("a\tDOMAIN_VEHICLE\tx\tqueue"))
    }

    @Test fun undeclaredBridgeErrorsNameTheLine() {
        assertTrue("line 3 (a): bridge \"queue\"" in fail("# header\n\na\tDOMAIN_VEHICLE\tx\tqueue"))
    }

    @Test fun aBridgeCannotReferenceItself() {
        val message = fail("a\tDOMAIN_VEHICLE\tx\t\nq\tMECHANISM_BRIDGE\t\tq")
        assertTrue("line 2 (q)" in message && "references itself" in message, message)
    }

    @Test fun rolesNotUsedByRowFilesAreRejected() {
        assertTrue("role must be one of" in fail("a\tCONCEPT\tx\t"))
    }
}

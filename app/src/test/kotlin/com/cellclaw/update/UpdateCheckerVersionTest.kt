package com.cellclaw.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckerVersionTest {

    @Test
    fun `parseVersion extracts semver from tag`() {
        assertEquals("0.4.5", UpdateChecker.parseVersion("v0.4.5"))
        assertEquals("0.2.0", UpdateChecker.parseVersion("v0.2.0-cn"))
        assertEquals("1.0.0", UpdateChecker.parseVersion("1.0.0"))
        assertNull(UpdateChecker.parseVersion("vlatest"))
        assertNull(UpdateChecker.parseVersion(""))
    }

    @Test
    fun `compareVersions orders semver correctly`() {
        assertEquals(-1, UpdateChecker.compareVersions("0.4.4", "0.4.5"))
        assertEquals(1, UpdateChecker.compareVersions("0.4.5", "0.4.4"))
        assertEquals(0, UpdateChecker.compareVersions("0.4.5", "0.4.5"))
        assertEquals(-1, UpdateChecker.compareVersions("0.4.9", "0.4.10"))
        assertEquals(1, UpdateChecker.compareVersions("1.0.0", "0.9.9"))
        assertEquals(1, UpdateChecker.compareVersions("0.4.5", "0.4"))
    }
}

package com.miao.appmcp

import com.miao.appmcp.util.VersionCompare
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCompareTest {

    @Test
    fun `newer versions detected`() {
        assertTrue(VersionCompare.isNewer("v1.3.0", "1.2.4"))
        assertTrue(VersionCompare.isNewer("1.10.0", "1.9.9"))
        assertTrue(VersionCompare.isNewer("2.0", "1.9.9"))
        assertTrue(VersionCompare.isNewer("1.2.5", "1.2.4"))
    }

    @Test
    fun `same or older versions not newer`() {
        assertFalse(VersionCompare.isNewer("1.2.4", "1.2.4"))
        assertFalse(VersionCompare.isNewer("v1.2.4", "1.2.4"))
        assertFalse(VersionCompare.isNewer("1.2.3", "1.2.4"))
        assertFalse(VersionCompare.isNewer("1.2", "1.2.4"))
    }

    @Test
    fun `prerelease suffix ignored`() {
        assertFalse(VersionCompare.isNewer("1.2.4", "1.2.4-beta"))
        assertTrue(VersionCompare.isNewer("1.2.5-beta", "1.2.4"))
    }
}

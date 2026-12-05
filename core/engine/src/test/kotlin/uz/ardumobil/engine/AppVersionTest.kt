package uz.ardumobil.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.ardumobil.engine.compile.AppVersion

class AppVersionTest {
    @Test fun parsesTags() {
        assertEquals(27, AppVersion.buildOf("v1.0.27"))
        assertEquals(5, AppVersion.buildOf("build-5"))
        assertEquals(null, AppVersion.buildOf("latest"))
        assertEquals(null, AppVersion.buildOf(null))
    }

    @Test fun comparesBuilds() {
        assertTrue(AppVersion.isNewer("v1.0.10", 9))
        assertFalse(AppVersion.isNewer("v1.0.9", 9))
        assertFalse(AppVersion.isNewer("v1.0.3", 9))
        assertFalse(AppVersion.isNewer("garbage", 1))
    }
}

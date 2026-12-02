package vn.droidtune.adb.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PopularAppsCatalogTest {

    @Test
    fun `displayNameFor resolves friendly names for known apps and formats unknown packages cleanly`() {
        assertEquals("Zalo", PopularAppsCatalog.displayNameFor("com.zing.zalo"))
        assertEquals("Messenger", PopularAppsCatalog.displayNameFor("com.facebook.orca"))
        assertEquals("Shopee", PopularAppsCatalog.displayNameFor("com.shopee.vn"))
        assertEquals("Whatsapp", PopularAppsCatalog.displayNameFor("com.example.whatsapp"))
    }

    @Test
    fun `messagingAppsOnDevice filters by installed packages and provides sensible fallback`() {
        val filtered = PopularAppsCatalog.messagingAppsOnDevice(
            setOf("com.zing.zalo", "org.telegram.messenger", "com.shopee.vn")
        )
        assertEquals(listOf("com.zing.zalo", "org.telegram.messenger"), filtered.map { it.pkg })

        val fallback = PopularAppsCatalog.messagingAppsOnDevice(emptySet())
        assertTrue(fallback.any { it.pkg == "com.zing.zalo" })
        assertTrue(fallback.any { it.pkg == "com.facebook.orca" })
    }
}

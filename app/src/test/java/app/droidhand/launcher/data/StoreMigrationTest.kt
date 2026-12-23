package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreMigrationTest {

    @Test
    fun migratesOldOfficialAvatarsToTwelvePresets() {
        assertEquals("preset:01", migrateOldAvatar("official:1"))
        assertEquals("preset:12", migrateOldAvatar("official:12"))
        assertEquals("preset:01", migrateOldAvatar("official:13"))
        assertEquals("preset:01", migrateOldAvatar("official:bad"))
        assertEquals("preset:12", migrateOldAvatar("official:0"))
        assertEquals("preset:05", migrateOldAvatar("preset:05"))
        assertEquals("content://photo/1", migrateOldAvatar("content://photo/1"))
        assertNull(migrateOldAvatar(null))
    }
}
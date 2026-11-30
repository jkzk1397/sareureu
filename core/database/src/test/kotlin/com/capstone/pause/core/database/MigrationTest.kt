package com.capstone.pause.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DB 마이그레이션: 1 → 2는 쓰지 않는 칸만 지우고 세션·구간 기록은 그대로 남긴다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PauseDatabase::class.java)

    @Test
    fun migrate1To2KeepsSessionsAndSegments() {
        helper.createDatabase(DB, 1).apply {
            execSQL(
                "INSERT INTO sessions (id, start, `end`, context, contextConfidence, contextConfirmed, entryType, " +
                    "entryValue, exitType, exitValue, swipes, medianSwipeIntervalSec, likes, otherClicks, " +
                    "maxFrictionLevel, extensions, stoppedByNudge, checkIn, source) VALUES " +
                    "(7, 1000, 1600, 'PRE_SLEEP', 'HIGH', 0, 'HOME', NULL, 'SCREEN_OFF', NULL, 40, 9.5, 2, 1, " +
                    "1, 0, 0, NULL, 'REAL')",
            )
            execSQL(
                "INSERT INTO segments (id, sessionId, packageName, surface, start, `end`) VALUES " +
                    "(1, 7, 'com.google.android.youtube', 'SHORTS', 1000, 1600)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB, 2, true)
        db.query("SELECT id, maxFrictionLevel, source FROM sessions").use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals(7L, c.getLong(0))
            assertEquals(1, c.getInt(1))
            assertEquals("REAL", c.getString(2))
        }
        db.query("SELECT sessionId, packageName FROM segments").use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals("com.google.android.youtube", c.getString(1))
        }
        for ((table, column) in listOf("sessions" to "swipes", "segments" to "surface")) {
            db.query("PRAGMA table_info($table)").use { c ->
                val names = buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                assertFalse(column in names, "$table.$column")
            }
        }
        db.close()
    }

    private companion object {
        const val DB = "migration-test"
    }
}

package com.nabd.tv

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDbMigrationTest {
    private val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDb::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migration1To2PreservesRowsAndDefaultsAddedTimestamp() {
        val databaseName = "room-migration-v1-v2-test"

        helper.createDatabase(databaseName, 1).apply {
            execSQL(
                """
                INSERT INTO items (
                    kind, idx, name, norm, normGrp, grp, url, logo, tvgId,
                    archiveDays, catchupSource, number, rating
                ) VALUES (
                    'live', 7, 'Example channel', 'example channel', 'other', 'Other',
                    'https://example.test/live/7.ts', NULL, NULL, 0, NULL, 7, NULL
                )
                """.trimIndent()
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            2,
            true,
            AppDb.MIGRATION_1_2
        )
        migrated.query("SELECT name, added FROM items WHERE pk = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Example channel", cursor.getString(0))
            assertEquals(0L, cursor.getLong(1))
        }
        migrated.close()
    }
}

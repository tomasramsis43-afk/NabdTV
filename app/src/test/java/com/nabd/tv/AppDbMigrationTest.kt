package com.nabd.tv

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDbMigrationTest {
    @Test
    fun migration1To2PreservesRowsAndDefaultsAddedTimestamp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "room-migration-v1-v2-test"
        context.deleteDatabase(databaseName)

        val legacyConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS items (
                            pk INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            kind TEXT NOT NULL,
                            idx INTEGER NOT NULL,
                            name TEXT NOT NULL,
                            norm TEXT NOT NULL,
                            normGrp TEXT NOT NULL,
                            grp TEXT NOT NULL,
                            url TEXT NOT NULL,
                            logo TEXT,
                            tvgId TEXT,
                            archiveDays INTEGER NOT NULL,
                            catchupSource TEXT,
                            number INTEGER NOT NULL,
                            rating TEXT
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_items_kind ON items(kind)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_items_norm ON items(norm)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                    db.execSQL(
                        "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '0bc4b3c19e465646d8083934aa2cb606')"
                    )
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()

        val legacyHelper = FrameworkSQLiteOpenHelperFactory().create(legacyConfig)
        legacyHelper.writableDatabase.execSQL(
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
        legacyHelper.close()

        val roomDb = Room.databaseBuilder(context, AppDb::class.java, databaseName)
            .allowMainThreadQueries()
            .addMigrations(AppDb.MIGRATION_1_2)
            .build()
        val migrated = roomDb.openHelper.writableDatabase
        migrated.query("SELECT name, added FROM items WHERE pk = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Example channel", cursor.getString(0))
            assertEquals(0L, cursor.getLong(1))
        }
        roomDb.close()
        context.deleteDatabase(databaseName)
    }
}

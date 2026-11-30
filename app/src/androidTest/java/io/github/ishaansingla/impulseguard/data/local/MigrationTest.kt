package io.github.ishaansingla.impulseguard.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseSource
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** v1 shipped on this branch already — real installs must upgrade without losing data. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @After fun cleanUp() {
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(dbName)
    }

    private fun createV1WithData() {
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO watched_apps VALUES ('z', 'Zomato', 'Food delivery', 'Z', 'ACCENT', 2000, 1)")
            execSQL("INSERT INTO watched_apps VALUES ('a', 'Amazon', 'Shopping', 'A', 'ACCENT2', 3000, 1)")
            execSQL("INSERT INTO watched_apps VALUES ('c', 'Chrome', 'Other', 'C', 'ACCENT2', 2000, 0)")
            execSQL("INSERT INTO watched_apps VALUES ('w', 'Weird', 'Something new', 'W', 'ACCENT2', 2000, 1)")
            execSQL("INSERT INTO sessions (id, appId, startTime, endTime, overlayShown) VALUES (1, 'z', 1000, 2000, 1)")
            execSQL("INSERT INTO sessions (id, appId, startTime, endTime, overlayShown) VALUES (2, 'a', 3000, NULL, 0)")
            execSQL(
                "INSERT INTO purchase_log (id, appId, sessionId, amount, tag, timestamp, note, source) " +
                    "VALUES (1, 'z', 1, 450, 'IMPULSE', 2500, NULL, 'MANUAL')",
            )
            // v1 had no foreign key on sessionId, so a dangling reference could exist.
            execSQL(
                "INSERT INTO purchase_log (id, appId, sessionId, amount, tag, timestamp, note, source) " +
                    "VALUES (2, 'a', 999, 300, 'PLANNED', 3500, 'gift', 'NOTIFICATION')",
            )
            close()
        }
    }

    @Test fun migrate1To2MatchesTheExportedSchema() {
        createV1WithData()
        // validateDroppedTables = true; throws if the migrated schema differs from 2.json at all.
        helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2).close()
    }

    @Test fun migrationConvertsCategoryLabelsToEnumNames() {
        createV1WithData()
        val db = helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2)
        val byPackage = db.query("SELECT packageName, category FROM watched_apps").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }
        assertEquals(mapOf("z" to "FOOD_DELIVERY", "a" to "SHOPPING", "c" to "OTHER", "w" to "OTHER"), byPackage)
        db.close()
    }

    @Test fun migrationKeepsPurchasesAndNullsDanglingSessionRefs() {
        createV1WithData()
        val db = helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2)
        db.query("SELECT id, sessionId, amount, tag, note, source, dedupeKey FROM purchase_log ORDER BY id").use { c ->
            c.moveToNext()
            assertEquals(1L, c.getLong(0)); assertEquals(1L, c.getLong(1)); assertEquals(450, c.getInt(2))
            assertNull(c.getString(6))
            c.moveToNext()
            assertEquals(2L, c.getLong(0))
            assertEquals("dangling ref nulled, row kept", true, c.isNull(1))
            assertEquals(300, c.getInt(2)); assertEquals("PLANNED", c.getString(3)); assertEquals("gift", c.getString(4))
            assertEquals("NOTIFICATION", c.getString(5))
        }
        db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        db.close()
    }

    @Test fun migratedDedupeKeyIsUnique() {
        createV1WithData()
        val db = helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2)
        val insert = "INSERT INTO purchase_log (appId, sessionId, amount, tag, timestamp, source, dedupeKey) " +
            "VALUES ('z', NULL, 1, 'IMPULSE', 1, 'NOTIFICATION', 'dup')"
        db.execSQL(insert)
        assertThrows(SQLiteConstraintException::class.java) { db.execSQL(insert) }
        db.close()
    }

    @Test fun v2ToV3MarksOldRecoveredSessions() {
        createV1WithData()
        helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2).close()
        val db = helper.runMigrationsAndValidate(dbName, 3, true, MIGRATION_2_3)
        db.query("SELECT COUNT(*) FROM sessions WHERE recovered = 1 AND endTime != startTime").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        db.close()
    }

    @Test fun roomOpensTheMigratedDatabaseAndReadsIt() = runBlocking {
        createV1WithData()
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        try {
            val apps = room.watchedAppDao().observeAll().first().associateBy { it.packageName }
            assertEquals(AppCategory.FOOD_DELIVERY, apps.getValue("z").category)
            assertEquals(AppCategory.OTHER, apps.getValue("w").category)
            assertEquals(1, room.sessionDao().countOpen())
            val purchase = room.purchaseLogDao().getById(2)!!
            assertEquals(PurchaseTag.PLANNED, purchase.tag)
            assertEquals(PurchaseSource.NOTIFICATION, purchase.source)
            assertNull(purchase.sessionId)
        } finally {
            room.close()
        }
    }
}

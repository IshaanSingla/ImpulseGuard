package com.example.impulseguard.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.impulseguard.model.AppCategory
import com.example.impulseguard.model.ColorRole
import com.example.impulseguard.model.PurchaseSource
import com.example.impulseguard.model.PurchaseTag
import com.example.impulseguard.testing.TestEnv
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Schema-level guarantees the repository relies on. */
@RunWith(AndroidJUnit4::class)
class DaoTest {
    private lateinit var env: TestEnv
    private val apps get() = env.db.watchedAppDao()
    private val sessions get() = env.db.sessionDao()
    private val purchases get() = env.db.purchaseLogDao()

    private fun app(pkg: String, category: AppCategory = AppCategory.OTHER) =
        WatchedAppEntity(pkg, pkg, category, "X", ColorRole.ACCENT, 2000, true)

    private fun purchase(appId: String, sessionId: Long?, amount: Int = 100, key: String? = null, tag: PurchaseTag = PurchaseTag.IMPULSE) =
        PurchaseLogEntity(appId = appId, sessionId = sessionId, amount = amount, tag = tag, timestamp = 1, source = PurchaseSource.MANUAL, dedupeKey = key)

    @Before fun setUp(): Unit = runBlocking {
        env = TestEnv()
        apps.insertIfAbsent(app("a", AppCategory.FOOD_DELIVERY))
        apps.insertIfAbsent(app("b", AppCategory.SHOPPING))
    }

    @After fun tearDown() = env.close()

    @Test fun insertIfAbsentReportsDuplicates() = runBlocking {
        assertEquals(-1L, apps.insertIfAbsent(app("a")))
    }

    @Test fun unknownEnumValuesDegradeInsteadOfCrashing() = runBlocking {
        env.db.openHelper.writableDatabase.execSQL(
            "INSERT INTO watched_apps VALUES ('future', 'F', 'CRYPTO', 'F', 'ULTRAVIOLET', 100, 1)",
        )
        val app = apps.getByPackage("future")!!
        assertEquals(AppCategory.OTHER, app.category)
        assertEquals(ColorRole.ACCENT, app.colorRole)

        env.db.openHelper.writableDatabase.execSQL(
            "INSERT INTO purchase_log (appId, amount, tag, timestamp, source) VALUES ('a', 5, 'SOMEDAY', 1, 'TELEPATHY')",
        )
        val row = purchases.getLastImpulseForApp("a") // 'SOMEDAY' isn't IMPULSE/REGRET in SQL...
        assertNull(row)
        val id = env.db.openHelper.readableDatabase.query(SimpleSQLiteQuery("SELECT MAX(id) FROM purchase_log")).use { it.moveToFirst(); it.getLong(0) }
        val read = purchases.getById(id)!! // ...but reading it back must not throw
        assertEquals(PurchaseTag.IMPULSE, read.tag)
        assertEquals(PurchaseSource.MANUAL, read.source)
    }

    @Test fun deletingAnAppCascadesToSessionsAndPurchases() = runBlocking {
        val s = sessions.insert(SessionEntity(appId = "a", startTime = 1))
        purchases.insert(purchase("a", s))
        apps.delete("a")
        assertNull(sessions.getById(s))
        assertEquals(0, sessions.countSince("a", 0))
    }

    @Test fun deletingASessionUnlinksItsPurchasesButKeepsThem() = runBlocking {
        val s = sessions.insert(SessionEntity(appId = "a", startTime = 1))
        val p = purchases.insert(purchase("a", s))
        env.db.openHelper.writableDatabase.execSQL("DELETE FROM sessions WHERE id = $s")
        val row = purchases.getById(p)!!
        assertNull(row.sessionId)
        assertEquals(100, row.amount)
    }

    @Test fun duplicateDedupeKeyIsIgnored() = runBlocking {
        assertTrue(purchases.insert(purchase("a", null, key = "k")) > 0)
        assertEquals(-1L, purchases.insert(purchase("a", null, key = "k")))
    }

    @Test fun nullDedupeKeysNeverCollide() = runBlocking {
        assertTrue(purchases.insert(purchase("a", null)) > 0)
        assertTrue(purchases.insert(purchase("a", null)) > 0)
    }

    @Test fun categorySumJoinsThroughTheAppsCategory() = runBlocking {
        purchases.insert(purchase("a", null, amount = 300))
        purchases.insert(purchase("b", null, amount = 700))
        assertEquals(300, purchases.sumSinceForCategory(AppCategory.FOOD_DELIVERY, 0))
        assertEquals(700, purchases.sumSinceForCategory(AppCategory.SHOPPING, 0))
        assertEquals(0, purchases.sumSinceForCategory(AppCategory.OTHER, 0))
    }

    @Test fun toggleIsAtomicInSql() = runBlocking {
        assertEquals(1, apps.toggleEnabled("a"))
        assertFalse(apps.getByPackage("a")!!.enabled)
        assertEquals(0, apps.toggleEnabled("missing"))
    }

    @Test fun reopenClearsEndTime() = runBlocking {
        val s = sessions.insert(SessionEntity(appId = "a", startTime = 1, endTime = 5))
        sessions.reopenSession(s)
        assertNull(sessions.getById(s)!!.endTime)
        assertEquals(1, sessions.countOpen())
    }
}

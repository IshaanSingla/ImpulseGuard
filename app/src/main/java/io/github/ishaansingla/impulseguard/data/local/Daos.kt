package io.github.ishaansingla.impulseguard.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchedAppDao {
    @Query("SELECT * FROM watched_apps ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<WatchedAppEntity>>

    @Query("SELECT * FROM watched_apps WHERE packageName = :packageName")
    suspend fun getByPackage(packageName: String): WatchedAppEntity?

    /** Returns -1 if the app is already watched — re-adding must not reset its limit or history. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(app: WatchedAppEntity): Long

    // Flipped in SQL, not read-then-written, so two quick taps toggle twice instead of racing.
    @Query("UPDATE watched_apps SET enabled = NOT enabled WHERE packageName = :packageName")
    suspend fun toggleEnabled(packageName: String): Int

    @Query("UPDATE watched_apps SET weeklyLimit = :weeklyLimit WHERE packageName = :packageName")
    suspend fun setWeeklyLimit(packageName: String, weeklyLimit: Int): Int

    @Query("DELETE FROM watched_apps WHERE packageName = :packageName")
    suspend fun delete(packageName: String): Int
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: SessionEntity): Long

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: Long): SessionEntity?

    @Query("SELECT * FROM sessions WHERE endTime IS NULL ORDER BY startTime DESC LIMIT 1")
    suspend fun getAnyOpenSession(): SessionEntity?

    @Query("SELECT * FROM sessions WHERE endTime IS NULL")
    suspend fun getOpenSessions(): List<SessionEntity>

    @Query("SELECT COUNT(*) FROM sessions WHERE endTime IS NULL")
    suspend fun countOpen(): Int

    @Query("UPDATE sessions SET endTime = :endTime WHERE id = :sessionId AND endTime IS NULL")
    suspend fun closeSession(sessionId: Long, endTime: Long): Int

    @Query("UPDATE sessions SET endTime = :endTime, recovered = 1 WHERE id = :sessionId AND endTime IS NULL")
    suspend fun closeRecovered(sessionId: Long, endTime: Long): Int

    @Query("UPDATE sessions SET endTime = NULL WHERE id = :sessionId")
    suspend fun reopenSession(sessionId: Long): Int

    @Query("UPDATE sessions SET overlayShown = 1 WHERE id = :sessionId")
    suspend fun markOverlayShown(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM sessions WHERE appId = :appId AND startTime >= :sinceMillis")
    suspend fun countSince(appId: String, sinceMillis: Long): Int

    @Query("SELECT appId FROM sessions ORDER BY startTime DESC LIMIT 1")
    suspend fun lastOpenedAppId(): String?

    @Query("SELECT * FROM sessions WHERE endTime IS NOT NULL ORDER BY endTime DESC LIMIT 1")
    suspend fun getMostRecentlyClosedSession(): SessionEntity?

    @Query("SELECT * FROM sessions WHERE appId = :appId AND endTime IS NOT NULL ORDER BY endTime DESC LIMIT 1")
    suspend fun getLastClosedSessionForApp(appId: String): SessionEntity?

    @Query("SELECT startTime FROM sessions WHERE appId = :appId AND startTime >= :sinceMillis")
    suspend fun startTimesForAppSince(appId: String, sinceMillis: Long): List<Long>

    @Query("SELECT COUNT(*) FROM sessions WHERE startTime >= :sinceMillis")
    fun observeCountSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT startTime FROM sessions WHERE startTime >= :sinceMillis")
    fun observeStartTimesSince(sinceMillis: Long): Flow<List<Long>>

    @Query(
        """
        SELECT s.id AS id, s.startTime AS startTime,
               NOT EXISTS (SELECT 1 FROM purchase_log p WHERE p.sessionId = s.id) AS won
        FROM sessions s
        WHERE s.endTime IS NOT NULL AND s.recovered = 0
        ORDER BY s.startTime DESC
        LIMIT :limit
        """,
    )
    fun observeRecentOutcomes(limit: Int): Flow<List<SessionOutcome>>

    /**
     * Closed sessions this period where the pause screen appeared and no purchase
     * followed — the "money saved" basis. Opens below the threshold never saw a pause,
     * so a quick order-status check can't be credited as restraint.
     */
    @Query(
        """
        SELECT COUNT(*) FROM sessions s
        WHERE s.startTime >= :sinceMillis AND s.endTime IS NOT NULL AND s.recovered = 0
          AND s.overlayShown = 1
          AND NOT EXISTS (SELECT 1 FROM purchase_log p WHERE p.sessionId = s.id)
        """,
    )
    fun observeWonCountSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT appId, COUNT(*) AS cnt FROM sessions WHERE startTime >= :sinceMillis GROUP BY appId")
    fun observeOpensSinceByApp(sinceMillis: Long): Flow<List<AppOpenCount>>
}

data class SessionOutcome(val id: Long, val startTime: Long, val won: Boolean)
data class AppOpenCount(val appId: String, val cnt: Int)

@Dao
interface PurchaseLogDao {
    @Query("SELECT * FROM purchase_log ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PurchaseLogEntity>>

    /** Returns -1 when [PurchaseLogEntity.dedupeKey] was already logged. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: PurchaseLogEntity): Long

    @Query("SELECT * FROM purchase_log WHERE id = :id")
    suspend fun getById(id: Long): PurchaseLogEntity?

    @Query("DELETE FROM purchase_log WHERE id = :id")
    suspend fun delete(id: Long): Int

    @Query("UPDATE purchase_log SET tag = :tag WHERE id = :id")
    suspend fun updateTag(id: Long, tag: PurchaseTag): Int

    @Query("SELECT COALESCE(SUM(amount), 0) FROM purchase_log WHERE timestamp >= :sinceMillis")
    fun observeSpentSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM purchase_log WHERE appId = :appId AND timestamp >= :sinceMillis")
    suspend fun sumSinceForApp(appId: String, sinceMillis: Long): Int

    @Query("SELECT AVG(amount) FROM purchase_log WHERE tag IN ('IMPULSE', 'REGRET')")
    fun observeAverageImpulseAmount(): Flow<Double?>

    @Query(
        """
        SELECT * FROM purchase_log
        WHERE appId = :appId AND tag IN ('IMPULSE', 'REGRET')
        ORDER BY timestamp DESC, id DESC LIMIT 1
        """,
    )
    suspend fun getLastImpulseForApp(appId: String): PurchaseLogEntity?

    @Query(
        """
        SELECT EXISTS (SELECT 1 FROM purchase_log
        WHERE sessionId = :sessionId AND amount = :amount AND timestamp >= :sinceMillis)
        """,
    )
    suspend fun existsSimilar(sessionId: Long, amount: Int, sinceMillis: Long): Boolean
}

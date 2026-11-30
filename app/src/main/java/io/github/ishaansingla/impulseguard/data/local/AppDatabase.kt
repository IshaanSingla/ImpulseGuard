package io.github.ishaansingla.impulseguard.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WatchedAppEntity::class, SessionEntity::class, PurchaseLogEntity::class],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun watchedAppDao(): WatchedAppDao
    abstract fun sessionDao(): SessionDao
    abstract fun purchaseLogDao(): PurchaseLogDao

    companion object {
        const val NAME = "impulseguard.db"

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
    }
}

/**
 * v1 → v2:
 *  - watched_apps.category: display labels ("Food delivery") → enum names (FOOD_DELIVERY)
 *  - sessions: index on endTime (open-session lookups run on every foreground change)
 *  - purchase_log: rebuilt to add the sessionId foreign key + index and the unique
 *    dedupeKey column. SQLite can't add a foreign key to an existing table, hence the copy.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            UPDATE watched_apps SET category = CASE category
                WHEN 'Food delivery' THEN 'FOOD_DELIVERY'
                WHEN 'Shopping' THEN 'SHOPPING'
                ELSE 'OTHER' END
            """.trimIndent(),
        )

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_endTime` ON `sessions` (`endTime`)")

        db.execSQL(PURCHASE_LOG_V2_CREATE.replace("`purchase_log`", "`purchase_log_new`"))
        // A sessionId pointing at a missing session would fail the new foreign key — null it.
        db.execSQL(
            """
            INSERT INTO purchase_log_new (id, appId, sessionId, amount, tag, timestamp, note, source, dedupeKey)
            SELECT id, appId,
                   CASE WHEN sessionId IN (SELECT id FROM sessions) THEN sessionId ELSE NULL END,
                   amount, tag, timestamp, note, source, NULL
            FROM purchase_log
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE purchase_log")
        db.execSQL("ALTER TABLE purchase_log_new RENAME TO purchase_log")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_log_appId` ON `purchase_log` (`appId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_log_timestamp` ON `purchase_log` (`timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_log_sessionId` ON `purchase_log` (`sessionId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_purchase_log_dedupeKey` ON `purchase_log` (`dedupeKey`)")
    }
}

/** v2 → v3: sessions.recovered — orphaned sessions closed on restart don't count as wins. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `sessions` ADD COLUMN `recovered` INTEGER NOT NULL DEFAULT 0")
        // Before v3, recovery closed orphans at their own start time — mark those too.
        db.execSQL("UPDATE `sessions` SET `recovered` = 1 WHERE `endTime` = `startTime`")
    }
}

// Must match the createSql Room exports for purchase_log in schemas/.../2.json.
private const val PURCHASE_LOG_V2_CREATE =
    "CREATE TABLE IF NOT EXISTS `purchase_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
        "`appId` TEXT NOT NULL, `sessionId` INTEGER, `amount` INTEGER NOT NULL, `tag` TEXT NOT NULL, " +
        "`timestamp` INTEGER NOT NULL, `note` TEXT, `source` TEXT NOT NULL, `dedupeKey` TEXT, " +
        "FOREIGN KEY(`appId`) REFERENCES `watched_apps`(`packageName`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
        "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"

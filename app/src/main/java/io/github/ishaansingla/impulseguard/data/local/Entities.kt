package io.github.ishaansingla.impulseguard.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.ColorRole
import io.github.ishaansingla.impulseguard.model.PurchaseSource
import io.github.ishaansingla.impulseguard.model.PurchaseTag

@Entity(tableName = "watched_apps")
data class WatchedAppEntity(
    @PrimaryKey val packageName: String,
    val name: String,
    val category: AppCategory,
    val initial: String,
    val colorRole: ColorRole,
    val weeklyLimit: Int,
    val enabled: Boolean,
)

/** One contiguous stretch of a watched app being in the foreground. */
@Entity(
    tableName = "sessions",
    foreignKeys = [
        ForeignKey(
            entity = WatchedAppEntity::class,
            parentColumns = ["packageName"],
            childColumns = ["appId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("appId"), Index("startTime"), Index("endTime")],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appId: String,
    val startTime: Long,
    val endTime: Long? = null,
    val overlayShown: Boolean = false,
    /** Closed by recovery after a process death: an open, but its outcome is unknown. */
    @ColumnInfo(defaultValue = "0") val recovered: Boolean = false,
)

@Entity(
    tableName = "purchase_log",
    foreignKeys = [
        ForeignKey(
            entity = WatchedAppEntity::class,
            parentColumns = ["packageName"],
            childColumns = ["appId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("appId"),
        Index("timestamp"),
        Index("sessionId"),
        // Notification-sourced purchases carry a key; SQLite treats NULLs as distinct,
        // so manual entries (null key) are never constrained.
        Index(value = ["dedupeKey"], unique = true),
    ],
)
data class PurchaseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appId: String,
    val sessionId: Long?,
    val amount: Int,
    val tag: PurchaseTag,
    val timestamp: Long,
    val note: String? = null,
    val source: PurchaseSource,
    val dedupeKey: String? = null,
)

/** Enums are stored by name; an unrecognised value degrades to a safe default instead of crashing. */
class Converters {
    @TypeConverter fun categoryToString(v: AppCategory): String = v.name
    @TypeConverter fun stringToCategory(v: String): AppCategory =
        AppCategory.entries.firstOrNull { it.name == v } ?: AppCategory.OTHER

    @TypeConverter fun colorToString(v: ColorRole): String = v.name
    @TypeConverter fun stringToColor(v: String): ColorRole =
        ColorRole.entries.firstOrNull { it.name == v } ?: ColorRole.ACCENT

    @TypeConverter fun tagToString(v: PurchaseTag): String = v.name
    @TypeConverter fun stringToTag(v: String): PurchaseTag =
        PurchaseTag.entries.firstOrNull { it.name == v } ?: PurchaseTag.IMPULSE

    @TypeConverter fun sourceToString(v: PurchaseSource): String = v.name
    @TypeConverter fun stringToSource(v: String): PurchaseSource =
        PurchaseSource.entries.firstOrNull { it.name == v } ?: PurchaseSource.MANUAL
}

package com.tamagoboro.kyoshin.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** 受信した地震情報（551）。1つの地震に複数の情報が来るので、地震ごとに最新を残す */
@Entity(tableName = "quakes", indices = [Index("time"), Index("eventKey")])
data class QuakeEntity(
    @PrimaryKey val id: String,
    val eventKey: String,
    val time: Long,
    val issueTime: Long,
    val issueType: String,
    val hypoName: String,
    val lat: Double,
    val lon: Double,
    val depth: Int,
    val mag: Double,
    val maxScale: Int,
    val myScale: Int,
    val raw: String,
)

@Entity(tableName = "tsunamis")
data class TsunamiEntity(
    @PrimaryKey val id: String,
    val issueTime: Long,
    val cancelled: Boolean,
    val maxGrade: String,
    val raw: String,
)

@Entity(tableName = "eews", indices = [Index("eventId")])
data class EewEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val eventId: String,
    val serial: Int,
    val source: String,
    val receivedAt: Long,
    val isWarning: Boolean,
    val isCancel: Boolean,
    val isTest: Boolean,
    val hypoName: String,
    val mag: Double,
    val maxScale: Int,
)

/** 開発者用：受信した生データ */
@Entity(tableName = "rawlog", indices = [Index("receivedAt")])
data class RawLog(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val receivedAt: Long,
    val source: String,
    val code: Int,
    val summary: String,
    val raw: String,
)

/** 強震モニターで記録した揺れ */
@Entity(tableName = "shakes")
data class ShakeRecord(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val startTime: Long,
    val endTime: Long,
    val maxIntensity: Double,
    val centerLat: Double,
    val centerLon: Double,
    val frames: Int,
    val file: String,
    val note: String,
)

/** 観測点名 → 座標（端末のジオコーダで調べた結果のキャッシュ） */
@Entity(tableName = "geocache")
data class GeoCache(
    @PrimaryKey val key: String,
    val lat: Double,
    val lon: Double,
    val ok: Boolean,
)

@Dao
interface QuakeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(q: QuakeEntity)

    @Query("SELECT * FROM quakes WHERE id = :id")
    suspend fun byId(id: String): QuakeEntity?

    @Query("SELECT * FROM quakes WHERE eventKey = :key ORDER BY issueTime DESC")
    suspend fun byEvent(key: String): List<QuakeEntity>

    @Query("DELETE FROM quakes WHERE eventKey = :key AND id != :keepId")
    suspend fun deleteOthers(key: String, keepId: String)

    @Query("SELECT * FROM quakes ORDER BY time DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<QuakeEntity>>

    @Query("SELECT * FROM quakes ORDER BY time DESC")
    suspend fun all(): List<QuakeEntity>

    @Query("SELECT * FROM quakes WHERE time >= :since ORDER BY time DESC")
    suspend fun since(since: Long): List<QuakeEntity>

    @Query("SELECT COUNT(*) FROM quakes")
    fun count(): Flow<Int>
}

@Dao
interface MiscDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTsunami(t: TsunamiEntity)

    @Query("SELECT * FROM tsunamis ORDER BY issueTime DESC LIMIT 1")
    fun latestTsunami(): Flow<TsunamiEntity?>

    @Query("SELECT * FROM tsunamis ORDER BY issueTime DESC LIMIT 30")
    fun tsunamis(): Flow<List<TsunamiEntity>>

    @Insert
    suspend fun insertEew(e: EewEntity)

    @Query("SELECT * FROM eews ORDER BY receivedAt DESC LIMIT 200")
    fun eews(): Flow<List<EewEntity>>

    @Insert
    suspend fun insertLog(l: RawLog)

    @Query("SELECT * FROM rawlog ORDER BY receivedAt DESC LIMIT 300")
    fun logs(): Flow<List<RawLog>>

    @Query("DELETE FROM rawlog WHERE rowId NOT IN (SELECT rowId FROM rawlog ORDER BY receivedAt DESC LIMIT 1000)")
    suspend fun trimLogs()

    @Query("DELETE FROM rawlog")
    suspend fun clearLogs()

    @Insert
    suspend fun insertShake(s: ShakeRecord): Long

    @Query("SELECT * FROM shakes ORDER BY startTime DESC")
    fun shakes(): Flow<List<ShakeRecord>>

    @Query("SELECT * FROM shakes WHERE rowId = :id")
    suspend fun shake(id: Long): ShakeRecord?

    @Query("DELETE FROM shakes WHERE rowId = :id")
    suspend fun deleteShake(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putGeo(g: GeoCache)

    @Query("SELECT * FROM geocache WHERE `key` IN (:keys)")
    suspend fun geos(keys: List<String>): List<GeoCache>
}

@Database(
    entities = [QuakeEntity::class, TsunamiEntity::class, EewEntity::class, RawLog::class, ShakeRecord::class, GeoCache::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun quakes(): QuakeDao
    abstract fun misc(): MiscDao

    companion object {
        @Volatile private var inst: AppDatabase? = null
        fun get(context: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "kyoshin.db")
                .fallbackToDestructiveMigration()
                .build().also { inst = it }
        }
    }
}

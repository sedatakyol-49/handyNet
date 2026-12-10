package app.phototriage.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** The user's decision for one MediaStore image. A row means "reviewed". */
enum class Decision { KEEP, TRASH, BACKUP }

@Entity(tableName = "decisions")
data class DecisionEntity(
    @PrimaryKey val mediaId: Long,
    val decision: Decision,
    val decidedAt: Long,
)

/** One copy this app made into the backup album, so the same source is never copied twice. */
@Entity(tableName = "backup_copies")
data class BackupCopyEntity(
    @PrimaryKey val sourceId: Long,
    val targetUri: String,
    val targetName: String,
    val createdAt: Long,
)

@Dao
interface DecisionDao {
    /** First decision wins (used for "keep"). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(rows: List<DecisionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<DecisionEntity>)

    @Query("SELECT mediaId FROM decisions WHERE mediaId IN (:ids)")
    suspend fun decidedAmong(ids: List<Long>): List<Long>

    @Query("SELECT * FROM decisions WHERE mediaId = :id")
    suspend fun get(id: Long): DecisionEntity?

    @Query("SELECT COUNT(*) FROM decisions WHERE decision = :decision AND decidedAt >= :sinceMillis")
    fun countSince(decision: Decision, sinceMillis: Long): Flow<Int>
}

@Dao
interface BackupCopyDao {
    @Query("SELECT * FROM backup_copies WHERE sourceId = :sourceId")
    suspend fun get(sourceId: Long): BackupCopyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: BackupCopyEntity)

    @Query("SELECT COUNT(*) FROM backup_copies")
    suspend fun count(): Int
}

@Database(entities = [DecisionEntity::class, BackupCopyEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun decisions(): DecisionDao
    abstract fun backupCopies(): BackupCopyDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "photo_triage.db").build()
    }
}

package it.micheledg.materialious.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One synced setting as last read from the account: [value] is the decrypted text, null when the account never set it. */
@Entity(tableName = "setting")
data class SettingEntity(@PrimaryKey val key: String, val value: String?, val fetchedAt: Long)

@Dao
interface SettingDao {
    @Query("SELECT * FROM setting")
    fun all(): Flow<List<SettingEntity>>

    @Query("SELECT MIN(fetchedAt) FROM setting")
    suspend fun oldestFetch(): Long?

    @Upsert
    suspend fun upsert(rows: List<SettingEntity>)
}

/** One database per profile (`profile-<id>.db`): switching profile never mixes their data. */
@Database(entities = [SettingEntity::class], version = 1)
abstract class ProfileDatabase : RoomDatabase() {
    abstract fun settings(): SettingDao

    companion object {
        fun fileName(profileId: String) = "profile-$profileId.db"
    }
}

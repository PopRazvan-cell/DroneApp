package ro.agridrone.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MissionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mission: MissionEntity)

    @Query("SELECT * FROM mission ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<MissionEntity>>

    @Query("SELECT * FROM mission WHERE id = :missionId")
    suspend fun getById(missionId: String): MissionEntity?

    @Query("UPDATE mission SET flownSyncedAt = :syncedAt WHERE id = :missionId")
    suspend fun markFlownSynced(
        missionId: String,
        syncedAt: Long,
    )

    @Query(
        """
        DELETE FROM mission
        WHERE flownSyncedAt IS NOT NULL
          AND flownSyncedAt < :cutoff
          AND NOT EXISTS (SELECT 1 FROM mission_run WHERE missionId = mission.id)
        """,
    )
    suspend fun deleteFlownSyncedBefore(cutoff: Long): Int
}

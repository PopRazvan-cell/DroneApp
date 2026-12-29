package ro.agridrone.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MissionRunDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(run: MissionRunEntity)

    @Query("SELECT * FROM mission_run WHERE localId = :localId")
    suspend fun getById(localId: String): MissionRunEntity?

    @Query("SELECT * FROM mission_run WHERE missionId = :missionId ORDER BY startedAt DESC")
    fun observeForMission(missionId: String): Flow<List<MissionRunEntity>>

    @Query("SELECT * FROM mission_run ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<MissionRunEntity>>

    @Query(
        """
        SELECT * FROM mission_run
        WHERE (status != 'in_progress' AND finalSyncedAt IS NULL)
           OR localId IN (SELECT DISTINCT localRunId FROM run_event_outbox WHERE sentAt IS NULL)
        ORDER BY startedAt ASC
        """,
    )
    suspend fun findRunsNeedingSync(): List<MissionRunEntity>

    @Query("UPDATE mission_run SET serverRunId = :serverRunId WHERE localId = :localId")
    suspend fun setServerRunId(
        localId: String,
        serverRunId: String,
    )

    @Query(
        """
        UPDATE mission_run
        SET status = :status,
            finishedAt = :finishedAt,
            lastPointIndex = COALESCE(:lastPointIndex, lastPointIndex)
        WHERE localId = :localId
        """,
    )
    suspend fun finish(
        localId: String,
        status: String,
        finishedAt: Long,
        lastPointIndex: Int?,
    )

    @Query(
        """
        UPDATE mission_run
        SET lastPointIndex =
            CASE
                WHEN lastPointIndex IS NULL OR lastPointIndex < :pointIndex THEN :pointIndex
                ELSE lastPointIndex
            END
        WHERE localId = :localId
        """,
    )
    suspend fun updateLastPointIfGreater(
        localId: String,
        pointIndex: Int,
    )

    @Query("UPDATE mission_run SET finalSyncedAt = :syncedAt WHERE localId = :localId")
    suspend fun markFinalSynced(
        localId: String,
        syncedAt: Long,
    )

    @Query("DELETE FROM mission_run WHERE finalSyncedAt IS NOT NULL AND finalSyncedAt < :cutoff")
    suspend fun deleteSyncedBefore(cutoff: Long): Int
}

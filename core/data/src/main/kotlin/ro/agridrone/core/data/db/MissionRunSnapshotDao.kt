package ro.agridrone.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface MissionRunSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: MissionRunSnapshotEntity)

    @Query("SELECT * FROM mission_run_snapshot WHERE localRunId = :localRunId")
    suspend fun getByRunId(localRunId: String): MissionRunSnapshotEntity?

    @Query("SELECT * FROM mission_run_snapshot WHERE missionId = :missionId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun findForMission(missionId: String): MissionRunSnapshotEntity?

    @Query("DELETE FROM mission_run_snapshot WHERE localRunId = :localRunId")
    suspend fun delete(localRunId: String)
}

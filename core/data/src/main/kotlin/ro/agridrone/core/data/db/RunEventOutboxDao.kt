package ro.agridrone.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RunEventOutboxDao {
    @Insert
    suspend fun insert(event: RunEventOutboxEntity): Long

    @Query("SELECT * FROM run_event_outbox WHERE localRunId = :localRunId ORDER BY id ASC")
    fun observeForRun(localRunId: String): Flow<List<RunEventOutboxEntity>>

    @Query(
        """
        SELECT * FROM run_event_outbox
        WHERE localRunId = :localRunId AND sentAt IS NULL
        ORDER BY id ASC
        LIMIT :limit
        """,
    )
    suspend fun getUnsent(
        localRunId: String,
        limit: Int,
    ): List<RunEventOutboxEntity>

    @Query("SELECT COUNT(*) FROM run_event_outbox WHERE localRunId = :localRunId AND sentAt IS NULL")
    suspend fun countUnsent(localRunId: String): Int

    @Query("SELECT COUNT(*) FROM run_event_outbox WHERE sentAt IS NULL")
    suspend fun countAllUnsent(): Int

    @Query("UPDATE run_event_outbox SET sentAt = :sentAt WHERE eventId IN (:eventIds) AND sentAt IS NULL")
    suspend fun markSent(
        eventIds: List<String>,
        sentAt: Long,
    ): Int

    @Query(
        """
        DELETE FROM run_event_outbox
        WHERE localRunId IN (
            SELECT localId FROM mission_run
            WHERE finalSyncedAt IS NOT NULL AND finalSyncedAt < :cutoff
        )
        """,
    )
    suspend fun deleteForSyncedRunsBefore(cutoff: Long): Int
}

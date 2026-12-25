package com.pendentai.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReminderEntity)

    @Query("UPDATE reminders SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: String)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM reminders WHERE LOWER(title) LIKE '%' || LOWER(:hint) || '%' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findByHint(hint: String): ReminderEntity?

    @Query("DELETE FROM reminders")
    suspend fun clearAll()
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TaskEntity)

    @Query("UPDATE tasks SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: String)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM tasks WHERE LOWER(title) LIKE '%' || LOWER(:hint) || '%' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findByHint(hint: String): TaskEntity?

    @Query("DELETE FROM tasks")
    suspend fun clearAll()
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: NoteEntity)

    @Query("SELECT * FROM notes ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun latest(): NoteEntity?

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM notes WHERE LOWER(title) LIKE '%' || LOWER(:hint) || '%' OR LOWER(body) LIKE '%' || LOWER(:hint) || '%' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findByHint(hint: String): NoteEntity?

    @Query("DELETE FROM notes")
    suspend fun clearAll()
}

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendar_links ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<CalendarLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CalendarLinkEntity)

    @Query("DELETE FROM calendar_links WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM calendar_links WHERE LOWER(title) LIKE '%' || LOWER(:hint) || '%' ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun findByHint(hint: String): CalendarLinkEntity?

    @Query("DELETE FROM calendar_links")
    suspend fun clearAll()
}

@Dao
interface ActionDao {
    @Query("SELECT * FROM action_requests ORDER BY createdAtMs DESC LIMIT 100")
    fun observeAll(): Flow<List<ActionRequestEntity>>

    @Query("SELECT * FROM action_requests WHERE status = 'pending' ORDER BY createdAtMs DESC")
    fun observePending(): Flow<List<ActionRequestEntity>>

    @Query("SELECT * FROM action_requests WHERE requestId = :id LIMIT 1")
    suspend fun getById(id: String): ActionRequestEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM action_requests WHERE idempotencyKey = :key AND status IN ('pending', 'executed'))")
    suspend fun hasRecentIdempotencyKey(key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ActionRequestEntity)

    @Query("UPDATE action_requests SET status = :status, linkedItemId = :linkedId WHERE requestId = :id")
    suspend fun updateStatus(id: String, status: String, linkedId: String? = null)

    @Query("DELETE FROM action_requests")
    suspend fun clearAll()
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_logs ORDER BY createdAtMs DESC LIMIT 150")
    fun observeAll(): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: AuditLogEntity)

    @Query("DELETE FROM audit_logs")
    suspend fun clearAll()
}

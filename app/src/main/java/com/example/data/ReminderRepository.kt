package com.example.data

import com.example.data.cloud.FirestoreRepository
import com.example.data.local.LocalRoomRepository
import com.example.model.BackupEnvelope
import com.example.model.ImportMode
import com.example.model.ReminderTask
import com.example.model.StreakLog
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow

class ReminderRepository(
    private val userId: String?,
    private val localRepo: LocalRoomRepository,
    private val cloudRepo: FirestoreRepository?
) {
    val isCloudMode: Boolean get() = !userId.isNullOrBlank() && cloudRepo != null

    fun observeTasks(): Flow<List<ReminderTask>> =
        if (isCloudMode) cloudRepo!!.observeTasks(userId!!) else localRepo.observeTasks()

    fun observePreferences(): Flow<UserPreferences> =
        if (isCloudMode) cloudRepo!!.observePreferences(userId!!) else localRepo.observePreferences()

    fun observeStreakLogs(): Flow<List<StreakLog>> =
        if (isCloudMode) cloudRepo!!.observeStreakLogs(userId!!) else localRepo.observeStreakLogs()

    suspend fun getAllTasksOnce(): Result<List<ReminderTask>> =
        if (isCloudMode) cloudRepo!!.getAllTasksOnce() else Result.success(localRepo.getAllTasksOnce())

    suspend fun getTaskById(taskId: String): Result<ReminderTask?> =
        if (isCloudMode) cloudRepo!!.getTaskById(taskId) else Result.success(localRepo.getTaskById(taskId))

    suspend fun getPreferencesOnce(): Result<UserPreferences> =
        if (isCloudMode) cloudRepo!!.getPreferencesOnce() else Result.success(localRepo.getPreferencesOnce())

    suspend fun upsertTask(task: ReminderTask): Result<Unit> =
        if (isCloudMode) cloudRepo!!.upsertTask(task) else localRepo.upsertTask(task)

    suspend fun deleteTask(taskId: String): Result<Unit> =
        if (isCloudMode) cloudRepo!!.deleteTask(taskId) else localRepo.deleteTask(taskId)

    suspend fun savePreferences(prefs: UserPreferences): Result<Unit> =
        if (isCloudMode) cloudRepo!!.savePreferences(prefs) else localRepo.savePreferences(prefs)

    suspend fun addStreakLog(log: StreakLog): Result<Unit> =
        if (isCloudMode) cloudRepo!!.addStreakLog(log) else localRepo.addStreakLog(log)

    suspend fun exportBackup(): Result<BackupEnvelope> {
        return try {
            val tasks = getAllTasksOnce().getOrThrow()
            val prefs = getPreferencesOnce().getOrThrow()
            val logs = if (isCloudMode) {
                cloudRepo!!.getStreakLogsOnce().getOrThrow()
            } else {
                localRepo.getStreakLogsOnce()
            }
            Result.success(
                BackupEnvelope(
                    schemaVersion = 1,
                    exportedAtMillis = System.currentTimeMillis(),
                    sourceMode = if (isCloudMode) "CLOUD" else "OFFLINE",
                    tasks = tasks,
                    preferences = prefs,
                    streakLogs = logs
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importBackup(envelope: BackupEnvelope, mode: ImportMode): Result<Unit> =
        if (!userId.isNullOrBlank()) {
            cloudRepo.importAll(envelope.tasks, envelope.preferences, envelope.streakLogs, mode)
        } else {
            localRepo.importAll(envelope.tasks, envelope.preferences, envelope.streakLogs, mode)
        }

    suspend fun hasLocalDataToMigrate(): Boolean {
        return localRepo.getAllTasksOnce().isNotEmpty() || localRepo.getStreakLogsOnce().isNotEmpty()
    }

    suspend fun migrateLocalToCloud(): Result<Int> {
        if (userId.isNullOrBlank()) return Result.failure(IllegalStateException("Not signed in"))
        val tasks = localRepo.getAllTasksOnce()
        val prefs = localRepo.getPreferencesOnce()
        val logs = localRepo.getStreakLogsOnce()
        return cloudRepo.importAll(tasks, prefs, logs, ImportMode.MERGE).map { tasks.size }
    }
}

package com.fitbyai.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory WorkoutDao implementation for fast JVM unit tests. */
class FakeWorkoutDao : WorkoutDao {
    private var profile: UserProfileEntity? = null
    private var profileHistory: List<ProfileHistoryEntity> = emptyList()
    private var tasks: List<WorkoutTaskEntity> = emptyList()
    private var history: List<WeeklyHistoryEntity> = emptyList()
    private var metadata: WeeklyMetadataEntity? = null

    private val profileFlow = MutableStateFlow<UserProfileEntity?>(null)
    private val profileHistoryFlow = MutableStateFlow<List<ProfileHistoryEntity>>(emptyList())
    private val tasksFlow = MutableStateFlow<List<WorkoutTaskEntity>>(emptyList())
    private val historyFlow = MutableStateFlow<List<WeeklyHistoryEntity>>(emptyList())
    private val metadataFlow = MutableStateFlow<WeeklyMetadataEntity?>(null)

    override fun getUserProfileFlow(): Flow<UserProfileEntity?> = profileFlow
    override suspend fun getUserProfile(): UserProfileEntity? = profile
    override suspend fun saveUserProfile(profile: UserProfileEntity) {
        this.profile = profile
        profileFlow.value = profile
    }

    override fun getProfileHistoryFlow(): Flow<List<ProfileHistoryEntity>> =
        profileHistoryFlow.map { list -> list.sortedByDescending { it.timestamp } }

    override suspend fun insertProfileHistory(history: ProfileHistoryEntity) {
        val nextId = (profileHistory.maxOfOrNull { it.id } ?: 0) + 1
        profileHistory = profileHistory + history.copy(id = nextId)
        profileHistoryFlow.value = profileHistory
    }

    override fun getTasksFlow(): Flow<List<WorkoutTaskEntity>> = tasksFlow
    override suspend fun getTasks(): List<WorkoutTaskEntity> = tasks
    override suspend fun insertTasks(tasks: List<WorkoutTaskEntity>) {
        val map = this.tasks.associateBy { it.taskId }.toMutableMap()
        tasks.forEach { map[it.taskId] = it }
        this.tasks = map.values.toList()
        tasksFlow.value = this.tasks
    }

    override suspend fun updateTaskStatus(taskId: String, completed: Boolean) {
        tasks = tasks.map { if (it.taskId == taskId) it.copy(completed = completed) else it }
        tasksFlow.value = tasks
    }

    override suspend fun deleteTask(taskId: String) {
        tasks = tasks.filterNot { it.taskId == taskId }
        tasksFlow.value = tasks
    }

    override suspend fun clearTasks() {
        tasks = emptyList()
        tasksFlow.value = tasks
    }

    override fun getHistoryFlow(): Flow<List<WeeklyHistoryEntity>> =
        historyFlow.map { list -> list.sortedBy { it.week } }

    override suspend fun getHistory(): List<WeeklyHistoryEntity> =
        history.sortedBy { it.week }

    override suspend fun insertHistory(history: WeeklyHistoryEntity) {
        val nextId = (this.history.maxOfOrNull { it.id } ?: 0) + 1
        this.history = this.history + history.copy(id = nextId)
        historyFlow.value = this.history
    }

    override suspend fun clearHistory() {
        history = emptyList()
        historyFlow.value = history
    }

    override fun getMetadataFlow(): Flow<WeeklyMetadataEntity?> = metadataFlow
    override suspend fun saveMetadata(metadata: WeeklyMetadataEntity) {
        this.metadata = metadata
        metadataFlow.value = metadata
    }

    override suspend fun clearMetadata() {
        metadata = null
        metadataFlow.value = null
    }

    override suspend fun clearProfileHistory() {
        profileHistory = emptyList()
        profileHistoryFlow.value = emptyList()
    }

    override suspend fun insertAllHistory(entries: List<WeeklyHistoryEntity>) {
        history = history + entries
        historyFlow.value = history
    }

    override suspend fun insertAllProfileHistory(entries: List<ProfileHistoryEntity>) {
        profileHistory = profileHistory + entries
        profileHistoryFlow.value = profileHistory
    }
}

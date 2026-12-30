package com.fitbyai.app.data

import com.fitbyai.app.i18n.AppLanguage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class WorkoutRepositoryTest {

    private fun sampleProfile() = UserProfileEntity(
        height = "180", age = "30", gender = "male", goal = "Hypertrophy",
        baseWeight = "80", baseWaist = "85", experience = "3", daysPerWeek = "4",
        equipment = "Full gym", limitations = "None"
    )

    private fun validProgramJson() = """
        {"exercises":[
          {"id":"bench_press","title":"Bench Press","weeklySets":3,
           "targetPerSet":"10-12 reps (RIR 2)","targetMuscle":"Chest","day":1},
          {"id":"barbell_squat","title":"Squat","weeklySets":2,
           "targetPerSet":"8 reps (RIR 2)","targetMuscle":"Legs","day":2}
        ]}
    """.trimIndent()

    @Test
    fun import_validProgram_expandsSetsAndSetsSevenDayDeadline() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)

        val result = repo.importJsonProgram(
            jsonRaw = validProgramJson(), newWeight = "79", newWaist = "83",
            sleep = "7.5", energy = 8, rpe = 7, pain = "No pain", feedback = "",
            language = AppLanguage.ENGLISH
        )

        assertTrue(result.isSuccess)
        val tasks = dao.getTasks()
        assertEquals(5, tasks.size)
        assertEquals(3, tasks.count { it.exerciseId == "bench_press" })
        assertEquals(2, tasks.count { it.exerciseId == "barbell_squat" })
        assertEquals(listOf(1, 2, 3), tasks.filter { it.exerciseId == "bench_press" }.map { it.setNumber })
        assertTrue(tasks.none { it.completed })
        assertEquals(1, tasks.first { it.exerciseId == "bench_press" }.day)
        assertEquals(2, tasks.first { it.exerciseId == "barbell_squat" }.day)

        val metadata = dao.getMetadataFlow().first()
        assertNotNull(metadata)
        assertEquals(7 * 24 * 60 * 60 * 1000L, metadata!!.deadlineTimestamp - metadata.uploadTimestamp)
    }

    @Test
    fun import_invalidProgram_doesNotArchiveExistingWeek() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)
        assertTrue(repo.importJsonProgram(validProgramJson(), "80", "85", "7.5", 8, 7, "", "", language = AppLanguage.ENGLISH).isSuccess)
        dao.updateTaskStatus(dao.getTasks().first().taskId, true)

        val invalidJson = """{"exercises":[{"id":"ok","title":"OK","weeklySets":2},{"id":"bad","title":"Bad","weeklySets":0}]}"""
        val result = repo.importJsonProgram(invalidJson, "79", "84", "7.5", 8, 7, "", "", language = AppLanguage.ENGLISH)

        assertTrue(result.isFailure)
        assertEquals("Invalid id, title or weeklySets value.", result.exceptionOrNull()?.message)
        assertEquals(5, dao.getTasks().size)
        assertTrue(dao.getHistory().isEmpty())
        assertTrue(dao.getTasks().any { it.completed })
    }

    @Test
    fun import_replacesWeekAndArchivesPreviousHistory() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)
        repo.saveUserProfile(sampleProfile())
        repo.importJsonProgram(validProgramJson(), "80", "85", "7.5", 8, 7, "No pain", "", language = AppLanguage.ENGLISH)
        dao.updateTaskStatus(dao.getTasks().first().taskId, true)
        dao.updateTaskStatus(dao.getTasks()[1].taskId, true)

        val result = repo.importJsonProgram(
            """{"exercises":[{"id":"deadlift","title":"Deadlift","weeklySets":4,"targetMuscle":"Back","day":1}]}""",
            "78.5", "82", "8.0", 9, 8, "No pain", "Felt strong",
            language = AppLanguage.ENGLISH
        )

        assertTrue(result.isSuccess)
        assertEquals(4, dao.getTasks().size)
        assertTrue(dao.getTasks().all { it.exerciseId == "deadlift" })
        val history = dao.getHistory()
        assertEquals(1, history.size)
        assertEquals(1, history.first().week)
        assertEquals(2, history.first().completedSets)
        assertEquals(5, history.first().totalSets)
        assertEquals(40, history.first().completionRate)
        assertEquals(78.5, history.first().weight, 0.001)
    }

    @Test
    fun exportAndRestoreBackup_roundTripsAllData() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)
        repo.saveUserProfile(sampleProfile())
        repo.importJsonProgram(validProgramJson(), "79", "83", "7.5", 8, 7, "No pain", "", language = AppLanguage.ENGLISH)
        val backup = repo.exportBackup()
        assertTrue(backup.contains("\"version\":1"))
        assertTrue(backup.contains("bench_press"))

        repo.resetAllData()
        assertNull(dao.getUserProfile())
        assertTrue(dao.getTasks().isEmpty())
        assertTrue(dao.getHistory().isEmpty())

        assertTrue(repo.restoreBackup(backup, AppLanguage.ENGLISH).isSuccess)
        assertEquals("180", dao.getUserProfile()?.height)
        assertEquals(1, dao.getProfileHistoryFlow().first().size)
        assertEquals(5, dao.getTasks().size)
        assertEquals(1, dao.getHistory().size)
        assertNotNull(dao.getMetadataFlow().first())
    }

    @Test
    fun restoreBackup_invalidJsonReturnsFailure() = runTest {
        val repo = WorkoutRepository(FakeWorkoutDao())
        assertTrue(repo.restoreBackup("not json", AppLanguage.PERSIAN).isFailure)
        assertTrue(repo.restoreBackup("{}", AppLanguage.ENGLISH).isFailure)
    }

    @Test
    fun generatePrompt_includesJointPainWarningAndDayAllocation() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)
        repo.saveUserProfile(sampleProfile())
        repo.importJsonProgram(validProgramJson(), "79", "83", "7.5", 8, 7, "", "", language = AppLanguage.ENGLISH)

        val englishPrompt = repo.generateAiPrompt(
            weight = "79", waist = "83", sleep = "7.5", energy = 8, rpe = 7,
            pain = "Knees", feedback = "Tired", muscleSoreness = "Normal",
            jointPain = "Knees", language = AppLanguage.ENGLISH
        )
        assertTrue(englishPrompt.contains("Biomechanical Warning"))
        assertTrue(englishPrompt.contains("Knees"))
        assertTrue(englishPrompt.contains("Workout Days per Week: 4 days"))
        assertTrue(englishPrompt.contains("\"day\""))

        val persianPrompt = repo.generateAiPrompt(
            weight = "79", waist = "83", sleep = "7.5", energy = 8, rpe = 7,
            pain = "زانو", feedback = "", muscleSoreness = "عادی / خفیف",
            jointPain = "زانو", language = AppLanguage.PERSIAN
        )
        assertTrue(persianPrompt.contains("هشدار ارزیابی بیومکانیک"))
        assertTrue(persianPrompt.contains("زانو"))
        assertTrue(persianPrompt.contains("4 روز در هفته"))
    }

    @Test
    fun saveProfile_snapshotsPreviousProfile() = runTest {
        val dao = FakeWorkoutDao()
        val repo = WorkoutRepository(dao)
        repo.saveUserProfile(sampleProfile())
        assertTrue(dao.getProfileHistoryFlow().first().isEmpty())

        repo.saveUserProfile(sampleProfile().copy(baseWeight = "78"))
        assertEquals("78", dao.getUserProfile()?.baseWeight)
        val snapshots = dao.getProfileHistoryFlow().first()
        assertEquals(1, snapshots.size)
        assertEquals("80", snapshots.first().baseWeight)
    }
}

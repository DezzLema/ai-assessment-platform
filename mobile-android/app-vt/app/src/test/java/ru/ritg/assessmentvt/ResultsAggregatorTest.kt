package ru.ritg.assessmentvt

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.model.Grade
import ru.ritg.assessmentvt.data.model.Grading
import ru.ritg.assessmentvt.ui.admin.results.ResultsAggregator

class ResultsAggregatorTest {

    @Test
    fun `grade is calculated by five point scale`() {
        assertEquals(Grade.EXCELLENT, Grading.gradeFor(100))
        assertEquals(Grade.EXCELLENT, Grading.gradeFor(85))
        assertEquals(Grade.GOOD, Grading.gradeFor(84))
        assertEquals(Grade.GOOD, Grading.gradeFor(70))
        assertEquals(Grade.SATISFACTORY, Grading.gradeFor(69))
        assertEquals(Grade.SATISFACTORY, Grading.gradeFor(60))
        assertEquals(Grade.FAILED, Grading.gradeFor(59))
        assertEquals(Grade.FAILED, Grading.gradeFor(0))
    }

    @Test
    fun `summary counts attempts students and passed students`() {
        val summary = ResultsAggregator.summarize(attempts())

        assertEquals(4, summary.attemptsCount)
        assertEquals(2, summary.studentsCount)
        assertEquals(2, summary.passedCount)
        assertEquals(73, summary.averageScore)
    }

    @Test
    fun `group by subject uses best attempt of each student`() {
        val groups = ResultsAggregator.bySubjects(attempts())

        assertEquals(2, groups.size)

        val firstSubject = groups.first { it.subjectId == "1" }
        assertEquals("Дисциплина 1", firstSubject.subjectTitle)
        assertEquals(2, firstSubject.students.size)
        assertEquals(3, firstSubject.attemptsCount)
        assertEquals(2, firstSubject.passedCount)
        assertEquals(80, firstSubject.averageScore)
        // Лучший результат сверху
        assertEquals(90, firstSubject.students.first().bestScore)
        assertEquals("1", firstSubject.students.last().userId)
        assertEquals(70, firstSubject.students.last().bestScore)
        assertEquals(2, firstSubject.students.last().attemptsCount)

        val secondSubject = groups.first { it.subjectId == "2" }
        assertEquals(1, secondSubject.students.size)
        assertEquals(60, secondSubject.averageScore)
    }

    @Test
    fun `group by direction aggregates disciplines`() {
        val groups = ResultsAggregator.byDirections(attempts())

        assertEquals(1, groups.size)
        val direction = groups.first()
        assertEquals("Направление A", direction.direction)
        assertEquals(2, direction.studentsCount)
        assertEquals(2, direction.passedStudentsCount)
        assertEquals(4, direction.attemptsCount)
        assertEquals(73, direction.averageScore)

        val firstDiscipline = direction.disciplines.first { it.subjectId == "1" }
        assertEquals(2, firstDiscipline.studentsCount)
        assertEquals(2, firstDiscipline.passedCount)
        assertEquals(3, firstDiscipline.attemptsCount)
        assertEquals(80, firstDiscipline.averageScore)
    }

    @Test
    fun `group by student aggregates subjects`() {
        val groups = ResultsAggregator.byStudents(attempts())

        assertEquals(2, groups.size)

        val firstStudent = groups.first { it.userId == "1" }
        assertEquals("Студент 1", firstStudent.name)
        assertEquals(3, firstStudent.attemptsCount)
        assertEquals(2, firstStudent.disciplines.size)
        assertEquals(2, firstStudent.passedSubjectsCount)
        assertEquals(65, firstStudent.averageScore)
        assertEquals(
            14L,
            firstStudent.disciplines.first { it.subjectId == "1" }.lastAttemptAt
        )

        val secondStudent = groups.first { it.userId == "2" }
        assertEquals(1, secondStudent.attemptsCount)
        assertEquals(1, secondStudent.passedSubjectsCount)
        assertEquals(90, secondStudent.averageScore)
    }

    @Test
    fun `unknown user and direction have readable fallbacks`() {
        val rows = listOf(
            attempt(
                id = "1",
                userId = "00000000-0000-0000-0000-000000000063",
                disciplineId = "7",
                score = 10,
                name = null,
                direction = "  ",
                subject = null
            )
        )

        val student = ResultsAggregator.byStudents(rows).single()
        assertEquals("Пользователь #00000000-0000-0000-0000-000000000063", student.name)
        assertEquals(ResultsAggregator.UNKNOWN_DIRECTION, student.direction)
        assertEquals("Тест #7", student.disciplines.single().subjectTitle)
        assertEquals(Grade.FAILED, student.disciplines.single().grade)
    }

    @Test
    fun `attempts waiting for review are not counted as zero`() {
        val rows = listOf(
            attempt(id = "1", userId = "1", disciplineId = "1", score = 80, finishedAt = 10),
            attempt(
                id = "2", userId = "1", disciplineId = "1", score = null,
                finishedAt = 11, needsReview = true
            ),
            attempt(
                id = "3", userId = "2", disciplineId = "2", score = null,
                finishedAt = 12, needsReview = true
            )
        )

        val summary = ResultsAggregator.summarize(rows)
        assertEquals(3, summary.attemptsCount)
        assertEquals(80, summary.averageScore)
        assertEquals(1, summary.passedCount)

        val reviewed = ResultsAggregator.bySubjects(rows).first { it.subjectId == "1" }
        assertEquals(80, reviewed.students.single().bestScore)
        assertEquals(80, reviewed.averageScore)
        assertEquals(true, reviewed.students.single().needsReview)

        val pendingOnly = ResultsAggregator.bySubjects(rows).first { it.subjectId == "2" }
        val student = pendingOnly.students.single()
        assertEquals(null, student.bestScore)
        assertEquals(null, student.grade)
        assertEquals(0, pendingOnly.passedCount)
        assertEquals(0, pendingOnly.averageScore)
    }

    private fun attempts(): List<AttemptResult> = listOf(
        attempt(id = "1", userId = "1", disciplineId = "1", score = 40, finishedAt = 10),
        attempt(id = "2", userId = "1", disciplineId = "1", score = 70, finishedAt = 14),
        attempt(id = "3", userId = "2", disciplineId = "1", score = 90, finishedAt = 12),
        attempt(id = "4", userId = "1", disciplineId = "2", score = 60, finishedAt = 13)
    )

    private fun attempt(
        id: String,
        userId: String,
        disciplineId: String,
        score: Int?,
        finishedAt: Long = id.toLong(),
        name: String? = "Студент $userId",
        direction: String? = "Направление A",
        subject: String? = "Дисциплина $disciplineId",
        needsReview: Boolean = false
    ) = AttemptResult(
        id = id,
        userId = userId,
        disciplineId = disciplineId,
        score = score,
        questionsTotal = 10,
        questionsAnswered = 10,
        startedAt = 0,
        finishedAt = finishedAt,
        userName = name,
        userEmail = "user$userId@test.ru",
        userDirection = direction,
        subjectTitle = subject,
        needsReview = needsReview
    )
}

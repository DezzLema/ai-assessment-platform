package ru.ritg.assessmentvt.ui.admin.results

import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.model.Grade
import ru.ritg.assessmentvt.data.model.Grading
import kotlin.math.roundToInt

enum class ResultsGroupBy(val label: String) {
    DISCIPLINE("Дисциплины"),
    DIRECTION("Направления"),
    STUDENT("Студенты")
}

data class ResultsSummary(
    val attemptsCount: Int,
    val studentsCount: Int,
    val passedCount: Int,
    val averageScore: Int
)

// Лучший результат студента по дисциплине.
data class StudentBestResult(
    val userId: String,
    val name: String,
    val direction: String,
    // null - по дисциплине ещё нет ни одной оценки, все попытки на проверке.
    val bestScore: Int?,
    val attemptsCount: Int,
    val lastAttemptAt: Long,
    // Хотя бы одна попытка ещё не подтверждена сервером.
    val needsReview: Boolean = false
) {
    val grade: Grade? get() = bestScore?.let { Grading.gradeFor(it) }
}

data class SubjectResults(
    val subjectId: String,
    val subjectTitle: String,
    val students: List<StudentBestResult>,
    val attemptsCount: Int,
    val passedCount: Int,
    val averageScore: Int
)

data class DirectionDisciplineResults(
    val subjectId: String,
    val subjectTitle: String,
    val studentsCount: Int,
    val passedCount: Int,
    val attemptsCount: Int,
    val averageScore: Int
)

data class DirectionResults(
    val direction: String,
    val studentsCount: Int,
    val passedStudentsCount: Int,
    val attemptsCount: Int,
    val averageScore: Int,
    val disciplines: List<DirectionDisciplineResults>
)

data class StudentDisciplineResults(
    val subjectId: String,
    val subjectTitle: String,
    // null - по дисциплине ещё нет ни одной оценки, все попытки на проверке.
    val bestScore: Int?,
    val attemptsCount: Int,
    val lastAttemptAt: Long,
    val needsReview: Boolean = false
) {
    val grade: Grade? get() = bestScore?.let { Grading.gradeFor(it) }
}

data class StudentResults(
    val userId: String,
    val name: String,
    val direction: String,
    val attemptsCount: Int,
    val passedSubjectsCount: Int,
    val averageScore: Int,
    val disciplines: List<StudentDisciplineResults>
)

// Агрегация попыток для админской статистики. Чистая логика, покрыта unit-тестами.
object ResultsAggregator {

    const val UNKNOWN_DIRECTION = "Направление не указано"

    // Сводка по всем попыткам.
    fun summarize(attempts: List<AttemptResult>): ResultsSummary {
        val bestByPair = bestByPair(attempts)
        return ResultsSummary(
            attemptsCount = attempts.size,
            studentsCount = attempts.map { it.userId }.distinct().size,
            // «Сдали» — студенты, у которых есть хотя бы одна сданная дисциплина
            passedCount = attempts
                .filter { (it.score ?: -1) >= Grading.PASS_SCORE }
                .map { it.userId }
                .distinct()
                .size,
            averageScore = average(bestByPair.values.filterNotNull())
        )
    }

    // Срез по предметам.
    fun bySubjects(attempts: List<AttemptResult>): List<SubjectResults> =
        attempts.groupBy { it.disciplineId }
            .map { (subjectId, rows) ->
                val students = rows.groupBy { it.userId }
                    .map { (userId, userRows) -> bestStudent(userId, userRows) }
                    .sortedWith(
                        compareByDescending<StudentBestResult> { it.bestScore ?: -1 }
                            .thenBy { it.name.lowercase() }
                    )

                SubjectResults(
                    subjectId = subjectId,
                    subjectTitle = subjectTitle(rows),
                    students = students,
                    attemptsCount = rows.size,
                    passedCount = students.count { (it.bestScore ?: -1) >= Grading.PASS_SCORE },
                    averageScore = average(students.mapNotNull { it.bestScore })
                )
            }
            .sortedBy { it.subjectTitle.lowercase() }

    // Срез по направлениям.
    fun byDirections(attempts: List<AttemptResult>): List<DirectionResults> =
        attempts.groupBy { it.directionOrUnknown() }
            .map { (direction, rows) ->
                val students = rows.groupBy { it.userId }
                val passedStudents = students.count { (_, userRows) ->
                    bestByPair(userRows).values.any { (it ?: -1) >= Grading.PASS_SCORE }
                }

                DirectionResults(
                    direction = direction,
                    studentsCount = students.size,
                    passedStudentsCount = passedStudents,
                    attemptsCount = rows.size,
                    averageScore = average(bestByPair(rows).values.filterNotNull()),
                    disciplines = rows.groupBy { it.disciplineId }
                        .map { (subjectId, subjectRows) ->
                            val subjectBest = bestByPair(subjectRows)
                            DirectionDisciplineResults(
                                subjectId = subjectId,
                                subjectTitle = subjectTitle(subjectRows),
                                studentsCount = subjectRows.map { it.userId }.distinct().size,
                                passedCount = subjectBest.values.count { (it ?: -1) >= Grading.PASS_SCORE },
                                attemptsCount = subjectRows.size,
                                averageScore = average(subjectBest.values.filterNotNull())
                            )
                        }
                        .sortedBy { it.subjectTitle.lowercase() }
                )
            }
            .sortedBy { it.direction.lowercase() }

    // Срез по студентам.
    fun byStudents(attempts: List<AttemptResult>): List<StudentResults> =
        attempts.groupBy { it.userId }
            .map { (userId, rows) ->
                val disciplines = rows.groupBy { it.disciplineId }
                    .map { (subjectId, subjectRows) ->
                        StudentDisciplineResults(
                            subjectId = subjectId,
                            subjectTitle = subjectTitle(subjectRows),
                            bestScore = subjectRows.mapNotNull { it.score }.maxOrNull(),
                            attemptsCount = subjectRows.size,
                            lastAttemptAt = subjectRows.maxOf { it.finishedAt },
                            needsReview = subjectRows.any { it.needsReview }
                        )
                    }
                    .sortedBy { it.subjectTitle.lowercase() }

                StudentResults(
                    userId = userId,
                    name = studentName(userId, rows),
                    direction = rows.first().directionOrUnknown(),
                    attemptsCount = rows.size,
                    passedSubjectsCount = disciplines.count { (it.bestScore ?: -1) >= Grading.PASS_SCORE },
                    averageScore = average(disciplines.mapNotNull { it.bestScore }),
                    disciplines = disciplines
                )
            }
            .sortedBy { it.name.lowercase() }

    // Лучший балл по каждой паре студент и дисциплина.
    private fun bestByPair(rows: List<AttemptResult>): Map<Pair<String, String>, Int?> =
        rows.groupBy { it.userId to it.disciplineId }
            .mapValues { (_, pairRows) -> pairRows.mapNotNull { it.score }.maxOrNull() }

    // Лучший результат студента по предмету.
    private fun bestStudent(userId: String, rows: List<AttemptResult>): StudentBestResult =
        StudentBestResult(
            userId = userId,
            name = studentName(userId, rows),
            direction = rows.first().directionOrUnknown(),
            bestScore = rows.mapNotNull { it.score }.maxOrNull(),
            attemptsCount = rows.size,
            lastAttemptAt = rows.maxOf { it.finishedAt },
            needsReview = rows.any { it.needsReview }
        )

    // Среднее по значениям.
    private fun average(values: Collection<Int>): Int =
        if (values.isEmpty()) 0 else values.average().roundToInt()

    // Направление или прочерк.
    private fun AttemptResult.directionOrUnknown(): String =
        userDirection?.takeIf { it.isNotBlank() } ?: UNKNOWN_DIRECTION

    // Имя студента или почта, если имени нет.
    private fun studentName(userId: String, rows: List<AttemptResult>): String =
        rows.firstNotNullOfOrNull { it.userName?.takeIf { name -> name.isNotBlank() } }
            ?: "Пользователь #$userId"

    // Название предмета.
    private fun subjectTitle(rows: List<AttemptResult>): String {
    val subject = rows.firstNotNullOfOrNull {
        it.subjectTitle?.takeIf { title -> title.isNotBlank() }
    }
    val assessment = rows.firstNotNullOfOrNull {
        it.assessmentTitle?.takeIf { title -> title.isNotBlank() }
    }

    return when {
        subject == null && assessment == null -> "Тест #${rows.first().disciplineId}"
        assessment == null -> subject.orEmpty()
        subject == null -> assessment
        subject.equals(assessment, ignoreCase = true) -> subject
        else -> "$subject — $assessment"
    }
}}

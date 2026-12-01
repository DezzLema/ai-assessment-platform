package ru.ritg.assessmentritg.ui.admin.results

import ru.ritg.assessmentritg.data.local.AttemptResult
import ru.ritg.assessmentritg.data.model.Grade
import ru.ritg.assessmentritg.data.model.Grading
import kotlin.math.roundToInt

enum class ResultsGroupBy(val label: String) {
    DISCIPLINE("Аттестации"),
    DIRECTION("Направления"),
    STUDENT("Сотрудники")
}

data class ResultsSummary(
    val attemptsCount: Int,
    val studentsCount: Int,
    val passedCount: Int,
    val averageScore: Int
)

/** Лучший результат сотрудника по аттестации (одна строка в срезе по аттестации). */
data class StudentBestResult(
    val userId: Int,
    val name: String,
    val direction: String,
    val bestScore: Int,
    val attemptsCount: Int,
    val lastAttemptAt: Long
) {
    val grade: Grade get() = Grading.gradeFor(bestScore)
}

data class SubjectResults(
    val subjectId: Int,
    val subjectTitle: String,
    val students: List<StudentBestResult>,
    val attemptsCount: Int,
    val passedCount: Int,
    val averageScore: Int
)

data class DirectionDisciplineResults(
    val subjectId: Int,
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
    val subjectId: Int,
    val subjectTitle: String,
    val bestScore: Int,
    val attemptsCount: Int,
    val lastAttemptAt: Long
) {
    val grade: Grade get() = Grading.gradeFor(bestScore)
}

data class StudentResults(
    val userId: Int,
    val name: String,
    val direction: String,
    val attemptsCount: Int,
    val passedSubjectsCount: Int,
    val averageScore: Int,
    val disciplines: List<StudentDisciplineResults>
)

/**
 * Чистая логика агрегации попыток для статистики методиста.
 * Вынесена отдельно, чтобы её можно было покрыть unit-тестами.
 */
object ResultsAggregator {

    const val UNKNOWN_DIRECTION = "Направление не указано"

    fun summarize(attempts: List<AttemptResult>): ResultsSummary {
        val bestByPair = bestByPair(attempts)
        return ResultsSummary(
            attemptsCount = attempts.size,
            studentsCount = attempts.map { it.userId }.distinct().size,
            // «Прошли» — сотрудники, у которых есть хотя бы одна пройденная аттестация
            passedCount = attempts
                .filter { it.score >= Grading.PASS_SCORE }
                .map { it.userId }
                .distinct()
                .size,
            averageScore = average(bestByPair.values)
        )
    }

    fun bySubjects(attempts: List<AttemptResult>): List<SubjectResults> =
        attempts.groupBy { it.disciplineId }
            .map { (subjectId, rows) ->
                val students = rows.groupBy { it.userId }
                    .map { (userId, userRows) -> bestStudent(userId, userRows) }
                    .sortedWith(
                        compareByDescending<StudentBestResult> { it.bestScore }
                            .thenBy { it.name.lowercase() }
                    )

                SubjectResults(
                    subjectId = subjectId,
                    subjectTitle = subjectTitle(rows),
                    students = students,
                    attemptsCount = rows.size,
                    passedCount = students.count { it.bestScore >= Grading.PASS_SCORE },
                    averageScore = average(students.map { it.bestScore })
                )
            }
            .sortedBy { it.subjectTitle.lowercase() }

    fun byDirections(attempts: List<AttemptResult>): List<DirectionResults> =
        attempts.groupBy { it.directionOrUnknown() }
            .map { (direction, rows) ->
                val students = rows.groupBy { it.userId }
                val passedStudents = students.count { (_, userRows) ->
                    bestByPair(userRows).values.any { it >= Grading.PASS_SCORE }
                }

                DirectionResults(
                    direction = direction,
                    studentsCount = students.size,
                    passedStudentsCount = passedStudents,
                    attemptsCount = rows.size,
                    averageScore = average(bestByPair(rows).values),
                    disciplines = rows.groupBy { it.disciplineId }
                        .map { (subjectId, subjectRows) ->
                            val subjectBest = bestByPair(subjectRows)
                            DirectionDisciplineResults(
                                subjectId = subjectId,
                                subjectTitle = subjectTitle(subjectRows),
                                studentsCount = subjectRows.map { it.userId }.distinct().size,
                                passedCount = subjectBest.values.count {
                                    it >= Grading.PASS_SCORE
                                },
                                attemptsCount = subjectRows.size,
                                averageScore = average(subjectBest.values)
                            )
                        }
                        .sortedBy { it.subjectTitle.lowercase() }
                )
            }
            .sortedBy { it.direction.lowercase() }

    fun byStudents(attempts: List<AttemptResult>): List<StudentResults> =
        attempts.groupBy { it.userId }
            .map { (userId, rows) ->
                val disciplines = rows.groupBy { it.disciplineId }
                    .map { (subjectId, subjectRows) ->
                        StudentDisciplineResults(
                            subjectId = subjectId,
                            subjectTitle = subjectTitle(subjectRows),
                            bestScore = subjectRows.maxOf { it.score },
                            attemptsCount = subjectRows.size,
                            lastAttemptAt = subjectRows.maxOf { it.finishedAt }
                        )
                    }
                    .sortedBy { it.subjectTitle.lowercase() }

                StudentResults(
                    userId = userId,
                    name = studentName(userId, rows),
                    direction = rows.first().directionOrUnknown(),
                    attemptsCount = rows.size,
                    passedSubjectsCount = disciplines.count {
                        it.bestScore >= Grading.PASS_SCORE
                    },
                    averageScore = average(disciplines.map { it.bestScore }),
                    disciplines = disciplines
                )
            }
            .sortedBy { it.name.lowercase() }

    /** Лучший балл по каждой паре «сотрудник — аттестация». */
    private fun bestByPair(rows: List<AttemptResult>): Map<Pair<Int, Int>, Int> =
        rows.groupBy { it.userId to it.disciplineId }
            .mapValues { (_, pairRows) -> pairRows.maxOf { it.score } }

    private fun bestStudent(userId: Int, rows: List<AttemptResult>): StudentBestResult =
        StudentBestResult(
            userId = userId,
            name = studentName(userId, rows),
            direction = rows.first().directionOrUnknown(),
            bestScore = rows.maxOf { it.score },
            attemptsCount = rows.size,
            lastAttemptAt = rows.maxOf { it.finishedAt }
        )

    private fun average(values: Collection<Int>): Int =
        if (values.isEmpty()) 0 else values.average().roundToInt()

    private fun AttemptResult.directionOrUnknown(): String =
        userDirection?.takeIf { it.isNotBlank() } ?: UNKNOWN_DIRECTION

    private fun studentName(userId: Int, rows: List<AttemptResult>): String =
        rows.firstNotNullOfOrNull { it.userName?.takeIf { name -> name.isNotBlank() } }
            ?: "Сотрудник #$userId"

    private fun subjectTitle(rows: List<AttemptResult>): String =
        rows.firstNotNullOfOrNull { it.subjectTitle?.takeIf { title -> title.isNotBlank() } }
            ?: "Аттестация #${rows.first().disciplineId}"
}

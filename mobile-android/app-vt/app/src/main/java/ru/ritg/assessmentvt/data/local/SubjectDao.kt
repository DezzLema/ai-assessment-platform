package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

/**
 * Предметы, тесты, банк вопросов и ключевые пункты.
 *
 * «Дисциплина» в интерфейсе — это тест (assessments): у него есть дедлайн,
 * длительность и количество вопросов. Предмет (subjects) — контейнер теста,
 * материалов и банка вопросов.
 */
@Dao
interface SubjectDao {

    // --- Предметы ---

    @Insert
    suspend fun insertSubject(subject: SubjectEntity)

    @Upsert
    suspend fun upsertSubject(subject: SubjectEntity)

    @Update
    suspend fun updateSubject(subject: SubjectEntity)

    @Query("SELECT * FROM subjects WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun subjectById(id: String): SubjectEntity?

    @Query("SELECT * FROM subjects WHERE deletedAt IS NULL ORDER BY title")
    suspend fun subjects(): List<SubjectEntity>

    @Query("SELECT * FROM subjects WHERE deletedAt IS NULL AND isActive = 1 ORDER BY title")
    suspend fun activeSubjects(): List<SubjectEntity>

    @Query("SELECT id FROM subjects WHERE deletedAt IS NULL")
    suspend fun activeSubjectIds(): List<String>

@Query("UPDATE subjects SET deletedAt = :at, isActive = 0, updatedAt = :at WHERE id = :id")
    suspend fun softDeleteSubject(id: String, at: Long)

    @Query("SELECT COUNT(*) FROM subjects WHERE deletedAt IS NULL")
    suspend fun countSubjects(): Int

    @Query("SELECT * FROM subjects WHERE title = :title AND deletedAt IS NULL LIMIT 1")
    suspend fun subjectByTitle(title: String): SubjectEntity?

    // --- Тесты ---

    @Insert
    suspend fun insertAssessment(assessment: AssessmentEntity)

    @Upsert
    suspend fun upsertAssessment(assessment: AssessmentEntity)

    @Update
    suspend fun updateAssessment(assessment: AssessmentEntity)

    @Query("SELECT * FROM assessments WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun assessmentById(id: String): AssessmentEntity?

    @Query(
        """
        SELECT * FROM assessments
        WHERE subjectId = :subjectId AND deletedAt IS NULL
        ORDER BY createdAt
        """
    )
    suspend fun assessmentsForSubject(subjectId: String): List<AssessmentEntity>

    @Query(
        """
        SELECT * FROM assessments
        WHERE subjectId = :subjectId AND deletedAt IS NULL
        ORDER BY createdAt
        LIMIT 1
        """
    )
    suspend fun primaryAssessmentForSubject(subjectId: String): AssessmentEntity?

    @Query("UPDATE assessments SET deletedAt = :at, updatedAt = :at WHERE subjectId = :subjectId")
    suspend fun softDeleteAssessmentsForSubject(subjectId: String, at: Long)

    /**
     * Предметы для главного экрана студента: папки, внутри которых лежат тесты.
     * Пустой предмет тоже показываем — иначе кажется, что он не сохранился.
     */
    @Query(
        """
        SELECT s.id AS subjectId,
               s.title AS title,
               s.description AS description,
               (
                   SELECT COUNT(*)
                   FROM assessments a
                   WHERE a.subjectId = s.id
                     AND a.deletedAt IS NULL
                     AND a.status = 'published'
                     AND a.isDefault = 0
                     AND a.questionsTotal > 0
               ) AS testsCount
        FROM subjects s
        WHERE s.deletedAt IS NULL AND s.isActive = 1
        ORDER BY s.title
        """
    )
    suspend fun studentSubjectCards(): List<StudentSubjectCard>

    /**
     * Тесты внутри выбранного предмета. Показываем только опубликованные
     * тесты, в которых уже есть вопросы.
     */
    @Query(
        """
        SELECT a.id AS assessmentId,
               a.subjectId AS subjectId,
               a.title AS title,
               a.description AS description,
               a.availableUntil AS availableUntil,
               a.durationMinutes AS durationMinutes,
               a.questionsCount AS questionsCount,
               a.status AS status,
               a.passingScore AS passingScore,
               (
                   SELECT CAST(ROUND(MAX(att.percent)) AS INTEGER)
                   FROM attempts att
                   WHERE att.assessmentId = a.id AND att.userId = :userId AND att.percent IS NOT NULL
               ) AS bestPercent
        FROM assessments a
        JOIN subjects s ON s.id = a.subjectId
        WHERE a.subjectId = :subjectId
          AND a.deletedAt IS NULL
          AND a.status = 'published'
          AND a.isDefault = 0
          AND a.questionsTotal > 0
          AND s.deletedAt IS NULL
          AND s.isActive = 1
        ORDER BY a.title
        """
    )
    suspend fun testsForSubject(subjectId: String, userId: String): List<AssessmentCard>

    /**
     * Список предметов для панели администратора: предмет + его основной тест.
     */
    @Query(
        """
        SELECT s.id AS subjectId,
               a.id AS assessmentId,
               s.title AS title,
               s.description AS description,
               a.availableUntil AS availableUntil,
               a.durationMinutes AS durationMinutes,
               a.questionsCount AS questionsCount,
               a.status AS status,
               s.isActive AS isSubjectActive
        FROM subjects s
        JOIN assessments a ON a.id = (
            SELECT a2.id FROM assessments a2
            WHERE a2.subjectId = s.id AND a2.deletedAt IS NULL
            ORDER BY a2.createdAt
            LIMIT 1
        )
        WHERE s.deletedAt IS NULL AND a.deletedAt IS NULL
        ORDER BY s.title
        """
    )
    suspend fun subjectCards(): List<SubjectCard>

    /**
     * Доступные студенту тесты: опубликованные, с названием предмета и лучшим процентом.
     */
    @Query(
        """
        SELECT a.id AS assessmentId,
               a.subjectId AS subjectId,
               a.title AS title,
               a.description AS description,
               a.availableUntil AS availableUntil,
               a.durationMinutes AS durationMinutes,
               a.questionsCount AS questionsCount,
               a.status AS status,
               a.passingScore AS passingScore,
               (
                   SELECT CAST(ROUND(MAX(att.percent)) AS INTEGER)
                   FROM attempts att
                   WHERE att.assessmentId = a.id AND att.userId = :userId AND att.percent IS NOT NULL
               ) AS bestPercent
        FROM assessments a
        JOIN subjects s ON s.id = a.subjectId
        WHERE a.deletedAt IS NULL
          AND a.status = 'published'
          AND s.deletedAt IS NULL
          AND s.isActive = 1
          AND a.questionsTotal > 0
        ORDER BY s.title, a.title
        """
    )
    suspend fun assessmentCards(userId: String): List<AssessmentCard>

    @Query(
        """
        SELECT a.id AS assessmentId,
               a.subjectId AS subjectId,
               s.title AS title,
               s.description AS description,
               a.availableUntil AS availableUntil,
               a.durationMinutes AS durationMinutes,
               a.questionsCount AS questionsCount,
               a.status AS status,
               a.passingScore AS passingScore,
               (
                   SELECT CAST(ROUND(MAX(att.percent)) AS INTEGER)
                   FROM attempts att
                   WHERE att.assessmentId = a.id AND att.userId = :userId AND att.percent IS NOT NULL
               ) AS bestPercent
        FROM assessments a
        JOIN subjects s ON s.id = a.subjectId
        WHERE a.id = :assessmentId AND a.deletedAt IS NULL
        LIMIT 1
        """
    )
    suspend fun assessmentCard(assessmentId: String, userId: String): AssessmentCard?

    @Query("SELECT COUNT(*) FROM assessments WHERE deletedAt IS NULL AND status = 'published'")
    suspend fun countPublishedAssessments(): Int

    /** Проставляет шкалу по умолчанию тестам, созданным без неё (в т.ч. миграцией). */
    @Query("UPDATE assessments SET gradeScaleId = :scaleId, updatedAt = :now WHERE gradeScaleId IS NULL")
    suspend fun backfillGradeScale(scaleId: String, now: Long)

    // --- Индивидуальные окна доступа ---

    @Insert
    suspend fun insertAssignment(assignment: AssessmentAssignmentEntity)

    @Query(
        """
        SELECT * FROM assessment_assignments
        WHERE assessmentId = :assessmentId AND (userId = :userId OR directionId = :directionId)
        """
    )
    suspend fun assignmentsFor(assessmentId: String, userId: String, directionId: String?): List<AssessmentAssignmentEntity>

    // --- Банк вопросов ---

    @Insert
    suspend fun insertQuestion(question: QuestionEntity)

    @Upsert
    suspend fun upsertQuestion(question: QuestionEntity)

    @Update
    suspend fun updateQuestion(question: QuestionEntity)

    @Query("SELECT * FROM questions WHERE id = :id LIMIT 1")
    suspend fun questionById(id: String): QuestionEntity?

    @Query(
        """
        SELECT * FROM questions
        WHERE subjectId = :subjectId AND deletedAt IS NULL AND status = 'active'
        ORDER BY createdAt
        """
    )
    suspend fun questionsForSubject(subjectId: String): List<QuestionEntity>

    @Query(
        """
        SELECT COUNT(*) FROM questions
        WHERE subjectId = :subjectId AND deletedAt IS NULL AND status = 'active'
        """
    )
    suspend fun countQuestions(subjectId: String): Int

    /** Случайная выборка вопросов предмета для теста, у которого состав не зафиксирован. */
    @Query(
        """
        SELECT * FROM questions
        WHERE subjectId = :subjectId AND deletedAt IS NULL AND status = 'active'
        ORDER BY RANDOM()
        LIMIT :limit
        """
    )
    suspend fun randomQuestions(subjectId: String, limit: Int): List<QuestionEntity>

    /** Вопросы, отобранные администратором для теста (assessment_questions). */
    @Query(
        """
        SELECT q.* FROM assessment_questions aq
        JOIN questions q ON q.id = aq.questionId
        WHERE aq.assessmentId = :assessmentId AND q.deletedAt IS NULL
        ORDER BY aq.position
        """
    )
    suspend fun selectedQuestions(assessmentId: String): List<QuestionEntity>

    @Query("UPDATE questions SET deletedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun softDeleteQuestion(id: String, at: Long)

    @Query("UPDATE questions SET status = 'archived', updatedAt = :at WHERE id = :id")
    suspend fun archiveQuestion(id: String, at: Long)

    @Query("UPDATE questions SET status = 'archived', updatedAt = :at WHERE subjectId = :subjectId AND deletedAt IS NULL")
    suspend fun archiveQuestionsForSubject(subjectId: String, at: Long)

    /** Сколько раз вопрос попал в попытки: такие вопросы нельзя удалять физически. */
    @Query("SELECT COUNT(*) FROM attempt_questions WHERE questionId = :questionId")
    suspend fun countAttemptUsages(questionId: String): Int

    // --- Ключевые пункты ---

    /**
     * `REPLACE` вместо падения на UNIQUE: банк вопросов может обновляться из двух мест
     * одновременно (опрос генерации и общий refresh), и тогда для одного вопроса
     * случайно пересекаются вставки пунктов с одинаковой позицией.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestionPoints(points: List<QuestionPointEntity>)

    @Query("SELECT * FROM question_points WHERE questionId = :questionId ORDER BY position")
    suspend fun questionPoints(questionId: String): List<QuestionPointEntity>

    @Query("DELETE FROM question_points WHERE questionId = :questionId")
    suspend fun deleteQuestionPoints(questionId: String)

    @Query("SELECT COUNT(*) FROM question_points WHERE questionId = :questionId")
    suspend fun countQuestionPoints(questionId: String): Int

    // --- Отобранные вопросы теста (если админ фиксирует состав) ---

    @Insert
    suspend fun insertAssessmentQuestions(items: List<AssessmentQuestionEntity>)

    @Query("SELECT * FROM assessment_questions WHERE assessmentId = :assessmentId ORDER BY position")
    suspend fun assessmentQuestions(assessmentId: String): List<AssessmentQuestionEntity>

    @Query("DELETE FROM assessment_questions WHERE assessmentId = :assessmentId")
    suspend fun deleteAssessmentQuestions(assessmentId: String)

    @Query("SELECT COUNT(*) FROM assessment_questions WHERE assessmentId = :assessmentId")
    suspend fun countAssessmentQuestions(assessmentId: String): Int
}

package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface SubjectDao {
    @Insert
    suspend fun insertSubject(subject: SubjectEntity): Long

    @Delete
    suspend fun deleteSubject(subject: SubjectEntity)

    @Query("SELECT * FROM subjects")
    suspend fun getAllSubjects(): List<SubjectEntity>

    @Query("SELECT * FROM subjects WHERE id = :id LIMIT 1")
    suspend fun getSubjectById(id: Int): SubjectEntity?

    /** Поиск аттестации по UUID сервера. */
    @Query("SELECT * FROM subjects WHERE externalId = :externalId AND externalId != '' LIMIT 1")
    suspend fun getSubjectByExternalId(externalId: String): SubjectEntity?

    @Update
    suspend fun updateSubject(subject: SubjectEntity)

    @Query("DELETE FROM subjects WHERE id = :id")
    suspend fun deleteSubjectById(id: Int)

    @Insert
    suspend fun insertQuestion(question: QuestionEntity): Long

    @Update
    suspend fun updateQuestion(question: QuestionEntity)

    @Query("SELECT * FROM questions WHERE subjectId = :subjectId")
    suspend fun getQuestionsForSubject(subjectId: Int): List<QuestionEntity>

    @Query("SELECT * FROM questions WHERE id = :id LIMIT 1")
    suspend fun getQuestionById(id: Int): QuestionEntity?

    /** Поиск вопроса по UUID сервера внутри аттестации. */
    @Query(
        "SELECT * FROM questions WHERE subjectId = :subjectId " +
            "AND externalId = :externalId AND externalId != '' LIMIT 1"
    )
    suspend fun getQuestionByExternalId(subjectId: Int, externalId: String): QuestionEntity?

    @Query("SELECT COUNT(*) FROM questions WHERE subjectId = :subjectId")
    suspend fun getQuestionsCount(subjectId: Int): Int

    @Delete
    suspend fun deleteQuestion(question: QuestionEntity)

    @Query("DELETE FROM questions WHERE subjectId = :subjectId")
    suspend fun deleteQuestionsForSubject(subjectId: Int)
}

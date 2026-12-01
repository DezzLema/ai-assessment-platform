package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AnswerReviewDao {

    @Insert
    suspend fun insertAll(reviews: List<AnswerReviewEntity>)

    @Query(
        "SELECT * FROM answer_reviews WHERE userId = :userId AND subjectId = :subjectId " +
            "ORDER BY createdAt DESC, id ASC"
    )
    suspend fun getForUserSubject(userId: Int, subjectId: Int): List<AnswerReviewEntity>

    @Query("SELECT * FROM answer_reviews WHERE attemptId = :attemptId ORDER BY id ASC")
    suspend fun getForAttempt(attemptId: Long): List<AnswerReviewEntity>
}

package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// Лог диалога: вопрос ассистента, ответ пользователя, обратная связь модели.
@Dao
interface DialogDao {

    @Insert
    suspend fun insertAll(messages: List<DialogMessageEntity>)

    @Insert
    suspend fun insert(message: DialogMessageEntity)

    @Query("SELECT * FROM dialog_messages WHERE attemptId = :attemptId ORDER BY sequence")
    suspend fun forAttempt(attemptId: String): List<DialogMessageEntity>

    @Query("SELECT * FROM dialog_messages ORDER BY createdAt DESC")
    fun allMessages(): Flow<List<DialogMessageEntity>>

    @Query("SELECT COALESCE(MAX(sequence), 0) + 1 FROM dialog_messages WHERE attemptId = :attemptId")
    suspend fun nextSequence(attemptId: String): Int

    @Query("SELECT COUNT(*) FROM dialog_messages WHERE attemptId = :attemptId")
    suspend fun countForAttempt(attemptId: String): Int

    // Перезаписывает комментарий по вопросу: сначала "Ожидает проверки",
    // потом балл и текст от сервера.
    @Query(
        """
        UPDATE dialog_messages SET content = :content
        WHERE attemptId = :attemptId AND questionId = :questionId AND messageType = 'feedback'
        """
    )
    suspend fun updateFeedback(attemptId: String, questionId: String?, content: String)

    // Чистит лог попытки перед повторной проверкой.
    @Query("DELETE FROM dialog_messages WHERE attemptId = :attemptId")
    suspend fun deleteForAttempt(attemptId: String)
}

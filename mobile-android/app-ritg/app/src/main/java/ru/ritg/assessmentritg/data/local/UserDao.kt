package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface UserDao {
    @Insert
    suspend fun insertUser(user: UserEntity): Long

    @Update
    suspend fun updateUser(user: UserEntity)

    @Query("SELECT * FROM users WHERE email = :email AND password = :password LIMIT 1")
    suspend fun login(email: String, password: String): UserEntity?

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmail(email: String): UserEntity?

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun getUserById(id: Int): UserEntity?

    /** Поиск локальной записи по UUID сервера. */
    @Query("SELECT * FROM users WHERE externalId = :externalId AND externalId != '' LIMIT 1")
    suspend fun getUserByExternalId(externalId: String): UserEntity?

    @Query("SELECT * FROM users")
    suspend fun getAllUsers(): List<UserEntity>

    @Query("SELECT COUNT(*) FROM users WHERE email = :email AND id != :excludeId")
    suspend fun countWithEmailExcept(email: String, excludeId: Int): Int

    @Query("DELETE FROM users WHERE id = :id")
    suspend fun deleteUser(id: Int)
}

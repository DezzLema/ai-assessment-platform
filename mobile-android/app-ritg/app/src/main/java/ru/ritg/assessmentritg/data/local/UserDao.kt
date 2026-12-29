package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

@Dao
interface UserDao {

    // Добавляет пользователя.
    @Insert
    suspend fun insert(user: UserEntity)

    // Вставляет или обновляет пользователя.
    @Upsert
    suspend fun upsert(user: UserEntity)

    // Обновляет пользователя.
    @Update
    suspend fun update(user: UserEntity)

    // Пользователь по id, удалённые не возвращаются.
    @Query("SELECT * FROM users WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(id: String): UserEntity?

    // Пользователь по почте, удалённые не возвращаются.
    @Query("SELECT * FROM users WHERE email = :email AND deletedAt IS NULL LIMIT 1")
    suspend fun findByEmail(email: String): UserEntity?

    // Пользователь по почте вместе с удалёнными.
    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun findByEmailIncludingDeleted(email: String): UserEntity?

    // Сколько всего пользователей.
    @Query("SELECT COUNT(*) FROM users")
    suspend fun countAll(): Int

    // Сколько активных администраторов.
    @Query("SELECT COUNT(*) FROM users WHERE role = 'admin' AND deletedAt IS NULL")
    suspend fun countAdmins(): Int

    // Занята ли почта.
    @Query("SELECT COUNT(*) FROM users WHERE email = :email")
    suspend fun countWithEmail(email: String): Int

    // Пользователи с названием направления.
    @Query(
        """
        SELECT u.id AS id,
               u.fullName AS fullName,
               u.email AS email,
               u.role AS role,
               u.status AS status,
               u.directionId AS directionId,
               d.title AS directionTitle,
               u.isProtected AS isProtected,
               u.emailVerifiedAt AS emailVerifiedAt,
               u.lastLoginAt AS lastLoginAt
        FROM users u
        LEFT JOIN directions d ON d.id = u.directionId
        WHERE u.deletedAt IS NULL
        ORDER BY u.fullName
        """
    )
    suspend fun listRows(): List<UserRow>

    // Строка пользователя для списка администратора.
    @Query(
        """
        SELECT u.id AS id,
               u.fullName AS fullName,
               u.email AS email,
               u.role AS role,
               u.status AS status,
               u.directionId AS directionId,
               d.title AS directionTitle,
               u.isProtected AS isProtected,
               u.emailVerifiedAt AS emailVerifiedAt,
               u.lastLoginAt AS lastLoginAt
        FROM users u
        LEFT JOIN directions d ON d.id = u.directionId
        WHERE u.id = :id AND u.deletedAt IS NULL
        LIMIT 1
        """
    )
    suspend fun rowById(id: String): UserRow?

    // Отмечает почту подтверждённой.
    @Query("UPDATE users SET emailVerifiedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun markEmailVerified(id: String, at: Long)

    // Считает неудачную попытку входа.
    @Query("UPDATE users SET failedLoginAttempts = failedLoginAttempts + 1, updatedAt = :now WHERE id = :id")
    suspend fun registerFailedLogin(id: String, now: Long)

    // Сбрасывает счётчик неудач и пишет время входа.
    @Query(
        "UPDATE users SET failedLoginAttempts = 0, lockedUntil = NULL, " +
            "lastLoginAt = :at, updatedAt = :at WHERE id = :id"
    )
    suspend fun registerSuccessfulLogin(id: String, at: Long)

    // Блокирует вход до указанного времени.
    @Query("UPDATE users SET lockedUntil = :until, updatedAt = :now WHERE id = :id")
    suspend fun lockUntil(id: String, until: Long, now: Long)

    // Помечает пользователя удалённым.
    @Query(
        "UPDATE users SET status = :status, deletedAt = :at, updatedAt = :at WHERE id = :id"
    )
    suspend fun softDelete(id: String, status: UserStatus, at: Long)

    // Фиксирует запрос на удаление аккаунта.
    @Query(
        "UPDATE users SET deletionRequestedAt = :requestedAt, purgeAfter = :purgeAfter, updatedAt = :requestedAt " +
            "WHERE id = :id"
    )
    suspend fun markDeletionRequested(id: String, requestedAt: Long, purgeAfter: Long)

    // Обновляет время изменения записи.
    @Query("UPDATE users SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: String, now: Long)
}

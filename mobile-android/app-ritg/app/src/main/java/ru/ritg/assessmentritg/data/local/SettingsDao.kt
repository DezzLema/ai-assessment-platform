package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Настройки экземпляра: бренд, подписи ролей, правила проверки. Секретов здесь нет. */
@Dao
interface SettingsDao {

    // Сохраняет настройку, заменяя значение с тем же ключом.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: AppSettingEntity)

    // Сохраняет настройку, только если ключа ещё нет.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun putIfAbsent(setting: AppSettingEntity)

    // Настройка по ключу.
    @Query("SELECT * FROM app_settings WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): AppSettingEntity?

    // Все настройки по алфавиту.
    @Query("SELECT * FROM app_settings ORDER BY `key`")
    suspend fun listAll(): List<AppSettingEntity>

    // Значение настройки по ключу.
    @Query("SELECT value FROM app_settings WHERE `key` = :key LIMIT 1")
    suspend fun value(key: String): String?

    // Сколько настроек сохранено.
    @Query("SELECT COUNT(*) FROM app_settings")
    suspend fun count(): Int
}

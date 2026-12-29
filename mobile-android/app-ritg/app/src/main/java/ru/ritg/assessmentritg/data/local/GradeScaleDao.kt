package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Шкалы оценок как данные: у ВТ пятибалльная шкала (2–5), у РИТГ — A–D. */
@Dao
interface GradeScaleDao {

    // Добавляет шкалу, если такой ещё нет.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertScale(scale: GradeScaleEntity)

    // Добавляет оценки шкалы.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<GradeScaleItemEntity>)

    // Шкала по умолчанию.
    @Query("SELECT * FROM grade_scales WHERE isDefault = 1 LIMIT 1")
    suspend fun defaultScale(): GradeScaleEntity?

    // Шкала по коду.
    @Query("SELECT * FROM grade_scales WHERE code = :code LIMIT 1")
    suspend fun byCode(code: String): GradeScaleEntity?

    // Шкала по id.
    @Query("SELECT * FROM grade_scales WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): GradeScaleEntity?

    // Оценки шкалы по порядку.
    @Query("SELECT * FROM grade_scale_items WHERE gradeScaleId = :scaleId ORDER BY sortOrder")
    suspend fun items(scaleId: String): List<GradeScaleItemEntity>

    // Оценка, в диапазон которой попадает процент.
    @Query(
        """
        SELECT * FROM grade_scale_items
        WHERE gradeScaleId = :scaleId AND :percent >= minPercent AND :percent <= maxPercent
        ORDER BY sortOrder
        LIMIT 1
        """
    )
    suspend fun itemForPercent(scaleId: String, percent: Double): GradeScaleItemEntity?

    // Сколько всего шкал.
    @Query("SELECT COUNT(*) FROM grade_scales")
    suspend fun count(): Int

    // Сколько оценок в шкале.
    @Query("SELECT COUNT(*) FROM grade_scale_items WHERE gradeScaleId = :scaleId")
    suspend fun countItems(scaleId: String): Int
}

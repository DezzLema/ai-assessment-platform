package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

// Шкалы оценок лежат в БД: у ВТ пятибалльная (2-5), у РИТГ A-D.
@Dao
interface GradeScaleDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertScale(scale: GradeScaleEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<GradeScaleItemEntity>)

    @Query("SELECT * FROM grade_scales WHERE isDefault = 1 LIMIT 1")
    suspend fun defaultScale(): GradeScaleEntity?

    @Query("SELECT * FROM grade_scales WHERE code = :code LIMIT 1")
    suspend fun byCode(code: String): GradeScaleEntity?

    @Query("SELECT * FROM grade_scales WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): GradeScaleEntity?

    @Query("SELECT * FROM grade_scale_items WHERE gradeScaleId = :scaleId ORDER BY sortOrder")
    suspend fun items(scaleId: String): List<GradeScaleItemEntity>

    // Ищет строку шкалы, в диапазон процентов которой попал результат.
    @Query(
        """
        SELECT * FROM grade_scale_items
        WHERE gradeScaleId = :scaleId AND :percent >= minPercent AND :percent <= maxPercent
        ORDER BY sortOrder
        LIMIT 1
        """
    )
    suspend fun itemForPercent(scaleId: String, percent: Double): GradeScaleItemEntity?

    @Query("SELECT COUNT(*) FROM grade_scales")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM grade_scale_items WHERE gradeScaleId = :scaleId")
    suspend fun countItems(scaleId: String): Int
}

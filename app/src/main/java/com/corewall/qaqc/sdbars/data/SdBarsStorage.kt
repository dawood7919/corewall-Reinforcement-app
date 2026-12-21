package com.corewall.qaqc.sdbars.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * رسمة SD Bars — **مستقلة عن الأدوار**: "الدور" هنا نص بيكتبه المهندس في
 * بيانات اللوحة، مش الدور الشغّال في التطبيق. الرسمة نفسها JSON واحد
 * ([documentJson]) لأنها شجرة كائنات متداخلة بتتحفظ وتترجع كوحدة واحدة.
 */
@Serializable
@Entity(tableName = "sd_drawings")
data class SdDrawingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val project: String = "",
    val building: String = "",
    val floor: String = "",
    val element: String = "",
    val number: String = "",
    val title: String = "",
    val revision: String = "0",
    val drawingDate: String = "",
    val engineer: String = "",
    val notes: String = "",
    val documentJson: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * لقطة إصدار: الرسمة وبياناتها لحظة إصدار مراجعة. بترجع زي ما هي، فمراجعة
 * اتبعتت للورشة مايقدرش تعديل بعدها يغيّرها.
 */
@Serializable
@Entity(tableName = "sd_revisions", indices = [Index(value = ["drawingId"])])
data class SdRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val drawingId: Long,
    val revision: String,
    val note: String,
    val documentJson: String,
    val metaJson: String,
    val createdAt: Long
)

@Dao
interface SdBarsDao {
    @Query("SELECT * FROM sd_drawings ORDER BY updatedAt DESC")
    fun observeDrawings(): Flow<List<SdDrawingEntity>>

    @Query("SELECT * FROM sd_drawings ORDER BY updatedAt DESC")
    suspend fun drawings(): List<SdDrawingEntity>

    @Query("SELECT * FROM sd_drawings WHERE id = :id")
    suspend fun drawing(id: Long): SdDrawingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(d: SdDrawingEntity): Long

    @Query("DELETE FROM sd_drawings WHERE id = :id")
    suspend fun deleteDrawing(id: Long)

    @Query("SELECT * FROM sd_revisions WHERE drawingId = :drawingId ORDER BY createdAt DESC")
    fun observeRevisions(drawingId: Long): Flow<List<SdRevisionEntity>>

    @Query("SELECT * FROM sd_revisions ORDER BY drawingId, createdAt")
    suspend fun allRevisions(): List<SdRevisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRevision(r: SdRevisionEntity): Long

    @Query("DELETE FROM sd_revisions WHERE drawingId = :drawingId")
    suspend fun deleteRevisions(drawingId: Long)
}

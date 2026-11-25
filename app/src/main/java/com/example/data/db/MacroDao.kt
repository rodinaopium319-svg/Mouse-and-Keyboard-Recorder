package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MacroDao {
    @Query("SELECT * FROM macro_recordings ORDER BY updatedAt DESC")
    fun getAllMacros(): Flow<List<MacroEntity>>

    @Query("SELECT * FROM macro_recordings WHERE id = :id LIMIT 1")
    suspend fun getMacroById(id: String): MacroEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMacro(macro: MacroEntity)

    @Query("DELETE FROM macro_recordings WHERE id = :id")
    suspend fun deleteMacroById(id: String)

    @Query("UPDATE macro_recordings SET name = :newName, locationPath = :newPath, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameMacro(id: String, newName: String, newPath: String, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM macro_recordings")
    suspend fun countMacros(): Int
}

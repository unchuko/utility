package app.unchuko.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.unchuko.data.entities.SitePreset
import kotlinx.coroutines.flow.Flow

@Dao
interface PresetDao {
    @Query("SELECT * FROM site_presets WHERE site = :site")
    suspend fun get(site: String): SitePreset?

    @Upsert
    suspend fun upsert(preset: SitePreset)

    @Query("SELECT * FROM site_presets ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SitePreset>>

    @Query("DELETE FROM site_presets WHERE site = :site")
    suspend fun delete(site: String)
}

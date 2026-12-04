package app.unchuko.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "site_presets")
data class SitePreset(
    @PrimaryKey val site: String,
    val selectionJson: String,
    val subtitlesLang: String?,
    val updatedAt: Long
)

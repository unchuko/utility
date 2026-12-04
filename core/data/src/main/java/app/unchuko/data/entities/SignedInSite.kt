package app.unchuko.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "signed_in_sites")
data class SignedInSite(
    @PrimaryKey val domain: String,
    val label: String,
    val signedInAt: Long
)

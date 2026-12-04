package app.unchuko.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.unchuko.data.entities.SignedInSite
import kotlinx.coroutines.flow.Flow

@Dao
interface SiteDao {
    @Query("SELECT * FROM signed_in_sites ORDER BY signedInAt DESC")
    fun observe(): Flow<List<SignedInSite>>

    @Upsert
    suspend fun upsert(site: SignedInSite)

    @Query("DELETE FROM signed_in_sites WHERE domain = :domain")
    suspend fun delete(domain: String)
}

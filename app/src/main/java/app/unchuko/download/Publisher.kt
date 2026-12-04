package app.unchuko.download

import app.unchuko.data.entities.MediaKind
import java.io.File

interface Publisher {
    suspend fun publish(file: File, kind: MediaKind, hidden: Boolean): String
}

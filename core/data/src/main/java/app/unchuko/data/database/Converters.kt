package app.unchuko.data.database

import androidx.room.TypeConverter
import app.unchuko.data.entities.MediaKind
import app.unchuko.data.entities.TaskState

class Converters {
    @TypeConverter
    fun fromMediaKind(value: MediaKind): String = value.name

    @TypeConverter
    fun toMediaKind(value: String): MediaKind = MediaKind.valueOf(value)

    @TypeConverter
    fun fromTaskState(value: TaskState): String = value.name

    @TypeConverter
    fun toTaskState(value: String): TaskState = TaskState.valueOf(value)
}

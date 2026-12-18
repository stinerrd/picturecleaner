package de.drepp.picturecleaner.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ImageState { SCORED, QUARANTINED, KEPT }

@Entity(tableName = "images", indices = [Index(value = ["originalPath"], unique = true)])
data class ImageEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalPath: String,
    val currentPath: String,
    val sizeBytes: Long,
    val score: Float,
    val state: ImageState,
    val embedding: ByteArray? = null,
    /**
     * Сольное селфи владельца из DCIM/Camera: ровно одно лицо и оно моё.
     * Такие записи — кандидаты по лицевому правилу, не по CLIP-баллу, и в
     * эталоны «оставить» не идут.
     */
    val ownerSolo: Boolean = false,
)

data class ScoreRow(val score: Float, val sizeBytes: Long)

/**
 * Решение пользователя по картинке: удалил (junk) или вернул. Живёт дольше
 * самого файла — на этих метках учится персональная модель.
 */
@Entity(tableName = "labels")
data class Label(
    @PrimaryKey val originalPath: String,
    val embedding: ByteArray,
    val junk: Boolean,
    val decidedAt: Long = System.currentTimeMillis(),
)

/**
 * Эталонное лицо владельца («это я»), зачисленное из частых лиц камеры.
 * Хранится эмбеддинг MobileFaceNet (нормированный, little-endian).
 * Таких записей несколько — разные ракурсы/освещение дают лучший порог.
 */
@Entity(tableName = "owner_faces")
data class OwnerFace(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val embedding: ByteArray,
)

/**
 * Фото из DCIM/Camera, уже прогнанное через детекцию лиц и признанное НЕ
 * сольным селфи владельца (лиц не одно или лицо чужое). Чтобы повторный скан
 * не гонял ML Kit + ONNX по тем же файлам, храним путь и mtime: при повторной
 * проверке такое фото пропускается, пока его mtime не изменился.
 * Сольные селфи сюда не пишутся — они лежат в `images` с ownerSolo = true.
 */
@Entity(tableName = "checked_photos")
data class CheckedPhoto(
    @PrimaryKey val path: String,
    val modifiedAt: Long,
)

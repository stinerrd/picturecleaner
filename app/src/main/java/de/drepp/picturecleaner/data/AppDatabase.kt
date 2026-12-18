package de.drepp.picturecleaner.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [ImageEntry::class, Label::class, OwnerFace::class, CheckedPhoto::class], version = 4)
abstract class AppDatabase : RoomDatabase() {
    abstract fun images(): ImageDao
    abstract fun labels(): LabelDao
    abstract fun ownerFaces(): OwnerFaceDao
    abstract fun checkedPhotos(): CheckedPhotoDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE images ADD COLUMN embedding BLOB")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS labels (originalPath TEXT NOT NULL, embedding BLOB NOT NULL, " +
                        "junk INTEGER NOT NULL, decidedAt INTEGER NOT NULL, PRIMARY KEY(originalPath))",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE images ADD COLUMN ownerSolo INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS owner_faces (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "embedding BLOB NOT NULL)",
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS checked_photos (path TEXT NOT NULL, " +
                        "modifiedAt INTEGER NOT NULL, PRIMARY KEY(path))",
                )
            }
        }

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "picturecleaner.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build().also { instance = it }
        }
    }
}

package de.komet.chat.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema version 2 adds [MessageEntity.kind]. Migrations are explicit on purpose:
 * `fallbackToDestructiveMigration()` would silently delete every chat on the device the
 * first time a column changes, which is not acceptable for local-only data.
 */
@Database(
    entities = [ConversationEntity::class, MessageEntity::class, ConnectionEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversations(): ConversationDao
    abstract fun messages(): MessageDao
    abstract fun connections(): ConnectionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN kind TEXT NOT NULL DEFAULT 'normal'")
            }
        }

        val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
    }
}

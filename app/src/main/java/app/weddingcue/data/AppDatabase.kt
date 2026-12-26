package app.weddingcue.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FolderEntity::class,
        TrackEntity::class,
        CueEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        QueueEntryEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folders(): FolderDao
    abstract fun tracks(): TrackDao
    abstract fun cues(): CueDao
    abstract fun playlists(): PlaylistDao
    abstract fun queue(): QueueDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "weddingcue.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .fallbackToDestructiveMigration()
                .build()
    }
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tracks ADD COLUMN musicalKey TEXT")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE playlist_entries ADD COLUMN addedOrder INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL("UPDATE playlist_entries SET addedOrder = position")
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE playlist_entries ADD COLUMN defaultOrder INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL("UPDATE playlist_entries SET defaultOrder = position")
    }
}

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tracks ADD COLUMN downbeatBeatIndex INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE tracks ADD COLUMN downbeatConfident INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE tracks ADD COLUMN tempoStable INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE tracks ADD COLUMN gridLocked INTEGER NOT NULL DEFAULT 0")
    }
}

private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tracks ADD COLUMN peak REAL")
    }
}

private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tracks ADD COLUMN fileStatus TEXT NOT NULL DEFAULT 'pending'")
        db.execSQL("ALTER TABLE tracks ADD COLUMN fileStatusReason TEXT")
        db.execSQL("ALTER TABLE tracks ADD COLUMN modifiedMs INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE tracks ADD COLUMN checkedSizeBytes INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE tracks ADD COLUMN checkedModifiedMs INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE tracks SET fileStatus = 'pending'")
    }
}

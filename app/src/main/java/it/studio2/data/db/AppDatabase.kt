package it.studio2.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PdfEntity::class,
        SessionEntity::class,
        ChapterEntity::class,
        StudiedRangeEntity::class,
        ProviderEntity::class,
        FlashcardEntity::class,
        FlashcardAttemptEntity::class,
        ResolvedConceptEntity::class,
        SettingEntity::class,
        ApiKeyStateEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun pdfDao(): PdfDao
    abstract fun sessionDao(): SessionDao
    abstract fun chapterDao(): ChapterDao
    abstract fun studiedRangeDao(): StudiedRangeDao
    abstract fun providerDao(): ProviderDao
    abstract fun flashcardDao(): FlashcardDao
    abstract fun resolvedConceptDao(): ResolvedConceptDao
    abstract fun settingDao(): SettingDao
    abstract fun apiKeyStateDao(): ApiKeyStateDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** v1 → v2: nuova tabella per lo stato di carica/scarica delle API key. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `api_key_states` (
                        `apiKey` TEXT NOT NULL,
                        `provider_id` TEXT NOT NULL,
                        `drained` INTEGER NOT NULL,
                        `cooldown_until` INTEGER NOT NULL,
                        `failures` INTEGER NOT NULL,
                        PRIMARY KEY(`apiKey`)
                    )"""
                )
            }
        }

        /** v2 → v3: rimossa la banca domande e i relativi tentativi. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `question_attempts`")
                db.execSQL("DROP TABLE IF EXISTS `questions`")
            }
        }

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "studio2.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}

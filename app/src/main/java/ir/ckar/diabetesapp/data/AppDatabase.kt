package ir.ckar.diabetesapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Native database. Name is new (the 1.8.21 log lived in WebView
 * localStorage, not SQLite), so creating it never overwrites legacy
 * data; migration reads legacy stores explicitly (data/migration).
 * allowBackup stays false in the manifest, as in 1.8.21: the medical
 * log must not ride cloud/device backup silently; the manager's own
 * backup file is the transfer path.
 */
@Database(
    entities = [
        EntryEntity::class, MutationEntity::class, SettingsEntity::class,
        SettingsHistoryEntity::class, CustomFoodEntity::class,
        UnknownFoodEntity::class, FavoriteEntity::class,
        UsualMealEntity::class, EducationReadEntity::class,
        ProcessedMutationEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao
    abstract fun mutations(): MutationDao
    abstract fun settings(): SettingsDao
    abstract fun foods(): FoodDao
    abstract fun processed(): ProcessedDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "diabetes-native.db",
                )
                    // No destructive fallback, ever: a schema bump without
                    // a written migration must fail loudly in testing,
                    // not wipe the family log on the phone.
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }

        /** v2 (test48): server-version column for CAS. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE entries ADD COLUMN " +
                        "baseUpdatedAtIso TEXT",
                )
            }
        }
    }
}

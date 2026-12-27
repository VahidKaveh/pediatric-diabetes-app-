package ir.example.diabetesapp.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Query(
        "SELECT * FROM entries WHERE deletedAt IS NULL " +
            "ORDER BY occurredAtMs DESC, localId DESC LIMIT :limit",
    )
    fun observeRecent(limit: Int = 1000): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries ORDER BY occurredAtMs DESC, localId DESC")
    fun all(): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE clientMutationId = :id LIMIT 1")
    fun byClientMutationId(id: String): EntryEntity?

    @Query("SELECT * FROM entries WHERE serverId = :id LIMIT 1")
    fun byServerId(id: Long): EntryEntity?

    @Query("SELECT clientMutationId FROM entries WHERE clientMutationId IS NOT NULL")
    fun allClientMutationIds(): List<String>

    @Query("SELECT COUNT(*) FROM entries WHERE deletedAt IS NULL")
    fun countLive(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(e: EntryEntity): Long

    @Update fun update(e: EntryEntity)

    @Query("DELETE FROM entries WHERE localId = :localId")
    fun deleteByLocalId(localId: Long)
}

@Dao
interface MutationDao {
    @Query("SELECT * FROM mutation_queue ORDER BY seq ASC")
    fun all(): List<MutationEntity>

    @Query("SELECT * FROM mutation_queue ORDER BY seq ASC")
    fun observeAll(): Flow<List<MutationEntity>>

    @Query("SELECT * FROM mutation_queue WHERE clientMutationId = :id LIMIT 1")
    fun byId(id: String): MutationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIgnore(m: MutationEntity): Long

    @Update fun update(m: MutationEntity)

    @Query("DELETE FROM mutation_queue WHERE clientMutationId = :id")
    fun delete(id: String)

    @Query("SELECT COALESCE(MAX(seq), 0) FROM mutation_queue")
    fun maxSeq(): Long

    @Query("SELECT COUNT(*) FROM mutation_queue WHERE state = 'PENDING'")
    fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM mutation_queue WHERE state = 'FAILED'")
    fun failedCount(): Int
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1 LIMIT 1")
    fun get(): SettingsEntity?

    @Query("SELECT * FROM settings WHERE id = 1 LIMIT 1")
    fun observe(): Flow<SettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(s: SettingsEntity)

    @Insert fun insertHistory(h: SettingsHistoryEntity): Long

    @Query("SELECT * FROM settings_history ORDER BY id DESC LIMIT :limit")
    fun history(limit: Int = 100): List<SettingsHistoryEntity>
}

@Dao
interface FoodDao {
    @Query("SELECT * FROM custom_foods ORDER BY name")
    fun customFoods(): List<CustomFoodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putCustomFood(f: CustomFoodEntity)

    @Query("DELETE FROM custom_foods WHERE clientKey = :key")
    fun deleteCustomFood(key: String)

    @Query("SELECT * FROM unknown_foods ORDER BY name")
    fun unknownFoods(): List<UnknownFoodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putUnknownFood(f: UnknownFoodEntity)

    @Query("DELETE FROM unknown_foods WHERE clientKey = :key")
    fun deleteUnknownFood(key: String)

    @Query("SELECT foodId FROM favorites")
    fun favorites(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE foodId = :foodId")
    fun removeFavorite(foodId: String)

    @Query("SELECT * FROM usual_meals ORDER BY name")
    fun usualMeals(): List<UsualMealEntity>

    @Insert fun insertUsualMeal(m: UsualMealEntity): Long

    @Query("DELETE FROM usual_meals WHERE id = :id")
    fun deleteUsualMeal(id: Long)

    @Query("SELECT cardId FROM education_read")
    fun educationRead(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun markEducation(e: EducationReadEntity)
}

@Dao
interface ProcessedDao {
    @Query("SELECT * FROM processed_mutations WHERE clientMutationId = :id LIMIT 1")
    fun byId(id: String): ProcessedMutationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIgnore(p: ProcessedMutationEntity): Long

    @Query("SELECT COUNT(*) FROM processed_mutations")
    fun count(): Int

    /** Shed oldest ledger rows under storage pressure; entries keep
     *  their own clientMutationId dedupe (mirrors 1.8.21 quota path). */
    @Query(
        "DELETE FROM processed_mutations WHERE clientMutationId IN " +
            "(SELECT clientMutationId FROM processed_mutations " +
            "ORDER BY processedAtMs ASC LIMIT :n)",
    )
    fun deleteOldest(n: Int)
}

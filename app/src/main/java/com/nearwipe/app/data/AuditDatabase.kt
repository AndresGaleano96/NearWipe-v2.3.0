package com.nearwipe.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface AuditLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLog)

    @Query("SELECT * FROM audit_log ORDER BY timestamp DESC")
    fun observe(): Flow<List<AuditLog>>
}

@Database(entities = [AuditLog::class], version = 1, exportSchema = false)
abstract class AuditDatabase : RoomDatabase() {
    abstract fun dao(): AuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: AuditDatabase? = null

        fun get(context: android.content.Context): AuditDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    AuditDatabase::class.java,
                    "nearwipe_audit.db"
                ).build().also { INSTANCE = it }
            }
    }
}

package com.dev.wristsynctimer.shared.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Shared v1 Room database used by both `:app` and `:wear`.
 */
@Database(
    entities = [
        CustomSoundEntity::class,
        TimerPresetEntity::class,
        ActiveTimerEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(TimerStatusConverter::class)
abstract class WristSyncDatabase : RoomDatabase() {
    abstract fun timerPresetDao(): TimerPresetDao
    abstract fun activeTimerDao(): ActiveTimerDao
    abstract fun customSoundDao(): CustomSoundDao

    companion object {
        const val DEFAULT_DATABASE_NAME: String = "wristsync_timer.db"

        fun builder(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): Builder<WristSyncDatabase> = Room.databaseBuilder(
            context.applicationContext,
            WristSyncDatabase::class.java,
            databaseName,
        )

        fun create(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): WristSyncDatabase = builder(context, databaseName).build()

        fun createInMemory(context: Context): WristSyncDatabase =
            Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                WristSyncDatabase::class.java,
            ).build()
    }
}

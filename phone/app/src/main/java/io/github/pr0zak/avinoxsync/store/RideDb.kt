package io.github.pr0zak.avinoxsync.store

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The phone's own ride database. Schema changes need a Migration and a
 * migration test (schemas are exported to phone/app/schemas/); a destructive
 * fallback is never used, so an update cannot drop rides.
 */
@Database(entities = [RideRow::class, RawFileRow::class, MetaRow::class], version = 1, exportSchema = true)
abstract class RideDb : RoomDatabase() {
    abstract fun rides(): RideDao

    companion object {
        const val NAME = "rides.db"

        @Volatile private var instance: RideDb? = null

        fun get(context: Context): RideDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, RideDb::class.java, NAME)
                .build().also { instance = it }
        }
    }
}

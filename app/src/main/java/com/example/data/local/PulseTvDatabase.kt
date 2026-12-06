package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.ChannelEntity
import com.example.data.model.EpgProgramEntity
import com.example.data.model.LocalMediaEntity
import com.example.data.model.StremioAddonEntity

@Database(
    entities = [
        StremioAddonEntity::class,
        ChannelEntity::class,
        EpgProgramEntity::class,
        LocalMediaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PulseTvDatabase : RoomDatabase() {
    abstract fun pulseTvDao(): PulseTvDao

    companion object {
        @Volatile
        private var INSTANCE: PulseTvDatabase? = null

        fun getInstance(context: Context): PulseTvDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseTvDatabase::class.java,
                    "pulsetv_database.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}

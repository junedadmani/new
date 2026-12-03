package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        NetworkConnectionEntity::class,
        MountedVolumeEntity::class,
        VaultFolderEntity::class,
        TrashItemEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class SkyFilesDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun networkConnectionDao(): NetworkConnectionDao
    abstract fun mountedVolumeDao(): MountedVolumeDao
    abstract fun vaultFolderDao(): VaultFolderDao
    abstract fun trashDao(): TrashDao

    companion object {
        @Volatile
        private var INSTANCE: SkyFilesDatabase? = null

        fun getInstance(context: Context): SkyFilesDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SkyFilesDatabase::class.java,
                    "skyfiles_db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE targetPath = :targetPath AND sourceType = :sourceType AND ((connectionId IS NULL AND :connectionId IS NULL) OR connectionId = :connectionId) LIMIT 1")
    suspend fun findMatching(targetPath: String, sourceType: String, connectionId: Long?): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface NetworkConnectionDao {
    @Query("SELECT * FROM network_connections ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<NetworkConnectionEntity>>

    @Query("SELECT * FROM network_connections WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): NetworkConnectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: NetworkConnectionEntity): Long

    @Update
    suspend fun update(entity: NetworkConnectionEntity)

    @Query("DELETE FROM network_connections WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MountedVolumeDao {
    @Query("SELECT * FROM mounted_volumes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MountedVolumeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MountedVolumeEntity): Long

    @Query("DELETE FROM mounted_volumes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface VaultFolderDao {
    @Query("SELECT * FROM vault_folders ORDER BY hiddenAt DESC")
    fun observeAll(): Flow<List<VaultFolderEntity>>

    @Query("SELECT * FROM vault_folders WHERE targetPath = :targetPath AND sourceType = :sourceType AND ((connectionId IS NULL AND :connectionId IS NULL) OR connectionId = :connectionId) LIMIT 1")
    suspend fun findMatching(targetPath: String, sourceType: String, connectionId: Long?): VaultFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VaultFolderEntity): Long

    @Query("DELETE FROM vault_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TrashDao {
    @Query("SELECT * FROM trash_items ORDER BY deletedAtMs DESC")
    fun observeAll(): Flow<List<TrashItemEntity>>

    @Query("SELECT * FROM trash_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TrashItemEntity?

    @Query("SELECT * FROM trash_items")
    suspend fun getAllOnce(): List<TrashItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TrashItemEntity): Long

    @Query("DELETE FROM trash_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trash_items")
    suspend fun deleteAll()
}

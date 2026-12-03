package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subtitle: String,
    val targetPath: String,
    val uriString: String? = null,
    val sourceType: String,
    val connectionId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "network_connections")
data class NetworkConnectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val shareOrPath: String,
    val username: String,
    val encryptedPassword: String,
    val useTls: Boolean,
    val isAnonymous: Boolean,
    val cloudProviderName: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "mounted_volumes")
data class MountedVolumeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val uriString: String,
    val isCloudProvider: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "vault_folders")
data class VaultFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val targetPath: String,
    val uriString: String? = null,
    val sourceType: String,
    val connectionId: Long? = null,
    val hiddenAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "trash_items")
data class TrashItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val originalPath: String,
    val originalParentPath: String,
    val originalUriString: String? = null,
    val sourceType: String,
    val connectionId: Long? = null,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val trashLocalPath: String,
    val deletedAtMs: Long = System.currentTimeMillis()
)

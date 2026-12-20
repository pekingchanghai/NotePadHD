package com.example.notepadhd.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume

/**
 * 设备上的可浏览存储根。Android 平板通常同时有内部存储和 SD 卡，
 * 这里统一枚举已挂载的 StorageVolume，供左侧文件树作为顶层目录展示。
 */
data class StorageRoot(
    val label: String,
    val path: String,
    val isRemovable: Boolean,
    val isPrimary: Boolean
)

object StorageVolumes {

    /** 返回所有已挂载、可列出的存储根；主存储排在最前。 */
    fun list(context: Context): List<StorageRoot> {
        val manager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val roots = mutableListOf<StorageRoot>()

        manager?.storageVolumes?.forEach { volume ->
            val dir = runCatching { volume.directory }.getOrNull() ?: return@forEach
            val state = runCatching { volume.state }.getOrNull()
            // 未挂载的 SD 卡路径不可浏览，先不列入
            if (state != null && state != Environment.MEDIA_MOUNTED) return@forEach
            val description = runCatching { volume.getDescription(context) }.getOrNull()
            val label = when {
                !description.isNullOrBlank() -> description
                volume.isPrimary -> "内部存储"
                volume.isRemovable -> "SD 卡"
                else -> dir.name
            }
            roots += StorageRoot(
                label = label,
                path = dir.absolutePath,
                isRemovable = volume.isRemovable,
                isPrimary = volume.isPrimary
            )
        }

        if (roots.isEmpty()) {
            val external = Environment.getExternalStorageDirectory()
            roots += StorageRoot("内部存储", external.absolutePath, false, true)
        }

        return roots
            .distinctBy { it.path }
            .sortedWith(compareByDescending<StorageRoot> { it.isPrimary }.thenBy { it.path })
    }
}

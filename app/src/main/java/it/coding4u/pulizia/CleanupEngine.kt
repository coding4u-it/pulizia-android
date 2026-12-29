package it.coding4u.pulizia

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class CleanupResult(
    val cacheDeleted: Boolean,
    val folderDeleted: Boolean,
    val failedItems: Int,
    val freedBytes: Long
)

data class FolderCleanupResult(
    val freedBytes: Long,
    val failedItems: Int,
    val error: String?
)

class CleanupEngine(private val context: Context) {
    fun cleanAppCache(): Long {
        var deleted = 0L
        val roots = mutableListOf(context.cacheDir)
        roots.addAll(context.externalCacheDirs.filterNotNull())
        roots.forEach { root ->
            root?.let {
                deleted += sizeOf(it)
                deleteRecursively(it)
            }
        }
        return deleted
    }

    fun cleanSelectedFolder(uri: Uri): FolderCleanupResult {
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: return FolderCleanupResult(0L, 0, "Selected folder unavailable")
        return try {
            var freed = 0L
            var failed = 0
            root.listFiles().forEach { item ->
                val size = documentSize(item)
                if (item.delete()) {
                    freed += size
                } else {
                    failed++
                }
            }
            FolderCleanupResult(freed, failed, null)
        } catch (e: Exception) {
            FolderCleanupResult(0L, 0, e.message ?: "Folder cleanup failed")
        }
    }

    fun appStorageSize(): Long =
        sizeOf(context.cacheDir) +
            context.externalCacheDirs.sumOf { it?.let(::sizeOf) ?: 0L } +
            sizeOf(context.filesDir)

    fun selectedFolderSize(uri: Uri): Long {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0L
        return root.listFiles().sumOf(::documentSize)
    }

    private fun documentSize(file: DocumentFile): Long =
        if (file.isDirectory) {
            file.listFiles().sumOf(::documentSize)
        } else {
            file.length().coerceAtLeast(0L)
        }

    private fun sizeOf(file: File): Long =
        if (file.isDirectory) file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        else file.length().coerceAtLeast(0L)

    private fun deleteRecursively(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach(::deleteRecursively)
        }
        file.delete()
    }
}

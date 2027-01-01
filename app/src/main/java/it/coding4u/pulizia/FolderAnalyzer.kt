package it.coding4u.pulizia

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.security.MessageDigest

data class FolderInsight(
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val folderCount: Int = 0,
    val largeFiles: List<DocumentFile> = emptyList(),
    val duplicates: List<DocumentFile> = emptyList(),
    val oldFiles: List<DocumentFile> = emptyList(),
    val emptyFolders: List<DocumentFile> = emptyList()
)

data class QuarantineItem(
    val uri: Uri,
    val name: String,
    val originalName: String,
    val originalRelativePath: String,
    val size: Long,
    val quarantinedAt: Long
)

class FolderAnalyzer(private val context: Context) {
    fun analyze(uri: Uri): FolderInsight {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return FolderInsight()
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val hashes = mutableMapOf<String, DocumentFile>()
        val duplicates = mutableListOf<DocumentFile>()
        files.forEach { file ->
            val hash = hash(file)
            if (hash != null) {
                val previous = hashes.putIfAbsent(hash, file)
                if (previous != null) duplicates += file
            }

        }
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        return FolderInsight(
            totalBytes = files.sumOf { it.length().coerceAtLeast(0L) },
            fileCount = files.size,
            folderCount = folders.size,
            largeFiles = files.filter { it.length() >= 10L * 1024 * 1024 },
            duplicates = duplicates,
            oldFiles = files.filter { it.lastModified() > 0 && it.lastModified() < cutoff },
            emptyFolders = folders.filter { it.listFiles().isEmpty() }
        )
    }

    fun analyzeAll(uris: List<Uri>): FolderInsight {
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        uris.forEach { uri ->
            val root = DocumentFile.fromTreeUri(context, uri) ?: return@forEach
            walk(root, files, folders)
        }
        val hashes = mutableMapOf<String, DocumentFile>()
        val duplicates = mutableListOf<DocumentFile>()
        files.forEach { file ->
            val hash = hash(file)
            if (hash != null) {
                val previous = hashes.putIfAbsent(hash, file)
                if (previous != null) duplicates += file
            }
        }
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        return FolderInsight(
            totalBytes = files.sumOf { it.length().coerceAtLeast(0L) },
            fileCount = files.size,
            folderCount = folders.size,
            largeFiles = files.filter { it.length() >= 10L * 1024 * 1024 },
            duplicates = duplicates,
            oldFiles = files.filter { it.lastModified() > 0 && it.lastModified() < cutoff },
            emptyFolders = folders.filter { it.listFiles().isEmpty() }
        )
    }

    fun deleteDuplicates(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val hashes = mutableMapOf<String, DocumentFile>()
        var deleted = 0
        files.forEach { file ->
            val hash = hash(file) ?: return@forEach
            if (hashes.containsKey(hash)) {
                if (file.delete()) deleted++
            } else {
                hashes[hash] = file
            }
        }
        return deleted
    }

    fun deleteEmptyFolders(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        var deleted = 0
        folders.sortedByDescending { it.uri.path?.length ?: 0 }.forEach { folder ->
            if (folder.listFiles().isEmpty() && folder.delete()) deleted++
        }
        return deleted
    }

    fun deleteOldFiles(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        return files.count {
            it.lastModified() > 0 && it.lastModified() < cutoff && it.delete()
        }
    }

    fun deleteOldFiles(uri: Uri, days: Int): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val cutoff = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
        return files.count {
            it.lastModified() > 0 && it.lastModified() < cutoff && it.delete()
        }
    }

    fun deleteLargeFiles(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        return files.count {
            it.length() >= 10L * 1024 * 1024 && it.delete()
        }
    }

    fun deleteLargeFiles(uri: Uri, minMegabytes: Int): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val threshold = minMegabytes.toLong() * 1024 * 1024
        return files.count {
            it.length() >= threshold && it.delete()
        }
    }

    fun quarantineOldFiles(uri: Uri, days: Int): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val cutoff = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
        return files.count {
            it.lastModified() > 0 && it.lastModified() < cutoff &&
                quarantineFile(root, it)
        }
    }

    fun quarantineLargeFiles(uri: Uri, minMegabytes: Int): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val threshold = minMegabytes.toLong() * 1024 * 1024
        return files.count {
            it.length() >= threshold && quarantineFile(root, it)
        }
    }

    fun quarantineDuplicates(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val hashes = mutableMapOf<String, DocumentFile>()
        var moved = 0
        files.forEach { file ->
            val hash = hash(file) ?: return@forEach
            if (hashes.containsKey(hash)) {
                if (quarantineFile(root, file)) moved++
            } else {
                hashes[hash] = file
            }
        }
        return moved
    }

    fun quarantineDuplicates(uri: Uri, keepNewest: Boolean): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val files = mutableListOf<DocumentFile>()
        val folders = mutableListOf<DocumentFile>()
        walk(root, files, folders)
        val groups = mutableMapOf<String, MutableList<DocumentFile>>()
        files.forEach { file ->
            val hash = hash(file) ?: return@forEach
            groups.getOrPut(hash) { mutableListOf() }.add(file)
        }
        var moved = 0
        groups.values.forEach { group ->
            if (group.size > 1) {
                val keep = if (keepNewest) {
                    group.maxByOrNull { it.lastModified() } ?: group.first()
                } else {
                    group.first()
                }
                group.filter { it.uri != keep.uri }.forEach {
                    if (quarantineFile(root, it)) moved++
                }
            }
        }
        return moved
    }

    fun restoreLatestQuarantine(uri: Uri): Boolean {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return false
        val quarantine = root.findFile(".pulizia-quarantine") ?: return false
        val latest = quarantine.listFiles()
            .filter { it.isFile }
            .maxByOrNull { it.lastModified() } ?: return false
        val restoreName = latest.name ?: return false
        val target = root.findFile(restoreName)
            ?: root.createFile("application/octet-stream", restoreName)
            ?: return false
        return copy(latest, target) && latest.delete()
    }

    fun quarantineItems(uri: Uri): List<QuarantineItem> {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
        val quarantine = root.findFile(".pulizia-quarantine") ?: return emptyList()
        return quarantine.listFiles().filter { it.isFile }.mapNotNull { file ->
            val metadata = metadataFile(root, file.name ?: return@mapNotNull null)
            val json = metadata?.let(::readJson)
            QuarantineItem(
                uri = file.uri,
                name = file.name ?: "",
                originalName = json?.optString("originalName") ?: file.name ?: "",
                originalRelativePath = json?.optString("originalRelativePath") ?: "",
                size = file.length().coerceAtLeast(0L),
                quarantinedAt = json?.optLong("quarantinedAt") ?: file.lastModified()
            )
        }.sortedByDescending { it.quarantinedAt }
    }

    fun restoreQuarantineItem(uri: Uri, item: QuarantineItem): Boolean {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return false
        val source = DocumentFile.fromSingleUri(context, item.uri) ?: return false
        val relative = item.originalRelativePath.trim('/').split('/').filter(String::isNotBlank)
        var parent = root
        relative.dropLast(1).forEach { segment ->
            parent = parent.findFile(segment) ?: parent.createDirectory(segment) ?: return false
        }
        val targetName = relative.lastOrNull() ?: item.originalName
        val target = parent.findFile(targetName)
            ?: parent.createFile(source.type ?: "application/octet-stream", targetName)
            ?: return false
        val ok = copy(source, target)
        if (ok) {
            source.delete()
            metadataFile(root, item.name)?.delete()
        }
        return ok
    }

    fun deleteQuarantineItem(uri: Uri, item: QuarantineItem): Boolean {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return false
        val source = DocumentFile.fromSingleUri(context, item.uri) ?: return false
        val ok = source.delete()
        if (ok) metadataFile(root, item.name)?.delete()
        return ok
    }

    fun emptyQuarantine(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val quarantine = root.findFile(".pulizia-quarantine") ?: return 0
        return quarantine.listFiles().count { it.delete() }
    }

    fun quarantineCount(uri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        return root.findFile(".pulizia-quarantine")?.listFiles()?.count { it.isFile } ?: 0
    }

    fun deleteExpiredQuarantine(uri: Uri, retentionDays: Int): Int {
        if (retentionDays < 0) return 0
        val root = DocumentFile.fromTreeUri(context, uri) ?: return 0
        val quarantine = root.findFile(".pulizia-quarantine") ?: return 0
        val cutoff = System.currentTimeMillis() - retentionDays.toLong() * 24 * 60 * 60 * 1000
        var deleted = 0
        quarantine.listFiles().filter { it.isFile && it.lastModified() < cutoff }.forEach {
            if (it.delete()) {
                metadataFile(root, it.name ?: "")?.delete()
                deleted++
            }
        }
        return deleted
    }

    private fun quarantineFile(root: DocumentFile, source: DocumentFile): Boolean {
        val quarantine = root.findFile(".pulizia-quarantine")
            ?: root.createDirectory(".pulizia-quarantine")
            ?: return false
        val name = source.name ?: return false
        val uniqueName = uniqueName(quarantine, name)
        val target = quarantine.createFile(source.type ?: "application/octet-stream", uniqueName)
            ?: return false
        val ok = copy(source, target) && source.delete()
        if (ok) {
            val relative = source.uri.lastPathSegment?.substringAfter(':') ?: source.name ?: ""
            writeMetadata(
                root,
                uniqueName,
                source.name ?: uniqueName,
                relative,
                source.length()
            )
        }
        return ok
    }

    private fun uniqueName(parent: DocumentFile, name: String): String {
        if (parent.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (parent.findFile("$base-$index$ext") != null) index++
        return "$base-$index$ext"
    }

    private fun copy(source: DocumentFile, target: DocumentFile): Boolean {
        return try {
            context.contentResolver.openInputStream(source.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri)?.use { output ->
                    input.copyTo(output)
                } ?: return false
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun metadataFile(root: DocumentFile, quarantineName: String): DocumentFile? {
            val metadata = root.findFile(".pulizia-metadata")
                ?: root.createDirectory(".pulizia-metadata")
            return metadata?.findFile("$quarantineName.json")
        }

    private fun writeMetadata(
            root: DocumentFile,
            quarantineName: String,
            originalName: String,
            relativePath: String,
            size: Long
        ) {
            val metadata = root.findFile(".pulizia-metadata")
                ?: root.createDirectory(".pulizia-metadata")
                ?: return
            val file = metadata.createFile("application/json", "$quarantineName.json") ?: return
            val json = JSONObject()
                .put("originalName", originalName)
                .put("originalRelativePath", relativePath)
                .put("size", size)
                .put("quarantinedAt", System.currentTimeMillis())
            context.contentResolver.openOutputStream(file.uri)?.use {
                it.write(json.toString().toByteArray())
            }
        }

    private fun readJson(file: DocumentFile): JSONObject? =
            try {
                context.contentResolver.openInputStream(file.uri)?.use {
                    JSONObject(it.bufferedReader().readText())
                }
            } catch (_: Exception) {
                null
            }

    private fun walk(
        current: DocumentFile,
        files: MutableList<DocumentFile>,
        folders: MutableList<DocumentFile>
    ) {
        current.listFiles().forEach { item ->
            if (item.isDirectory) {
                folders += item
                walk(item, files, folders)
            } else if (item.isFile) {
                files += item
            }
        }
    }

    private fun hash(file: DocumentFile): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(file.uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }
}

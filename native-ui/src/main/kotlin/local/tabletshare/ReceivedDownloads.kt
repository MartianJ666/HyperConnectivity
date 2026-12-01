package local.tabletshare

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale

/** All received types use the public Download root, never a media-specific folder. */
object ReceivedDownloads {
    class SaveException(cause: Exception) : IOException("无法保存到 Download 文件夹", cause)

    @JvmStatic
    @Throws(IOException::class)
    fun publish(context: Context, files: List<File>): List<Uri> {
        val resolver = context.contentResolver
        val created = ArrayList<Uri>()
        try {
            files.forEach { file ->
                checkInterrupted()
                if (!file.isFile) throw IOException("接收文件不存在")
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "application/octet-stream"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("无法创建下载文件")
                created.add(uri)
                resolver.openOutputStream(uri, "w")?.use { output ->
                    file.inputStream().buffered().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            checkInterrupted()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count); copied += count
                        }
                        if (copied != file.length()) throw IOException("文件长度不一致")
                    }
                } ?: throw IOException("无法写入下载文件")
            }
            checkInterrupted()
            // Publish the whole batch only after every file has been copied successfully.
            val operations = ArrayList(created.map { uri ->
                ContentProviderOperation.newUpdate(uri).withValue(MediaStore.MediaColumns.IS_PENDING, 0).withExpectedCount(1).build()
            })
            if (operations.isNotEmpty()) resolver.applyBatch(MediaStore.AUTHORITY, operations)
            return created
        } catch (failure: Exception) {
            // Only these newly created rows belong to this transaction. Existing downloads
            // (including same-named files) are never overwritten or deleted.
            created.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
            throw SaveException(failure)
        }
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("保存已取消")
    }

    /** Retire the old private file list without stranding its contents. */
    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun migrateLegacy(context: Context): Int {
        val external = context.getExternalFilesDir(null) ?: return 0
        val root = File(external, "Received")
        if (!root.isDirectory) return 0
        val ledger = context.getSharedPreferences("download_migration", Context.MODE_PRIVATE)
        val files = root.walkTopDown().filter { it.isFile && !it.name.matches(Regex("incoming-[0-9]+\\.tar")) }.toList()
        var count = 0
        files.forEach { file ->
            val key = file.relativeTo(root).path
            val previous = ledger.getString(key, null)?.let(Uri::parse)
            val exists = previous != null && runCatching {
                context.contentResolver.query(previous, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
            }.getOrDefault(false)
            if (!exists) {
                val saved = publish(context, listOf(file)).single()
                if (!ledger.edit().putString(key, saved.toString()).commit()) throw IOException("无法记录旧文件迁移状态")
                count++
            }
            if (file.delete()) ledger.edit().remove(key).commit()
        }
        root.walkBottomUp().filter { it.isDirectory }.forEach { it.delete() } // Empty directories only.
        return count
    }
}

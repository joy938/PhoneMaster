package com.joy.phonemaster

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

class LocalFileProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.joy.phonemaster.fileprovider"

        fun uriFor(file: File): Uri {
            return Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .path("file")
                .appendQueryParameter("path", file.absolutePath)
                .build()
        }

        fun mimeFor(file: File): String {
            val ext = file.extension.lowercase(Locale.US)
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
                "mp4", "mkv", "avi", "mov", "3gp", "webm" -> "video/*"
                "jpg", "jpeg", "png", "webp", "gif" -> "image/*"
                "pdf" -> "application/pdf"
                "mp3", "m4a", "wav", "ogg", "aac" -> "audio/*"
                else -> "*/*"
            }
        }
    }

    override fun onCreate(): Boolean = true

    private fun resolveSafeFile(uri: Uri): File? {
        val raw = uri.getQueryParameter("path") ?: return null
        val f = File(raw)
        val rootPath = Environment.getExternalStorageDirectory().canonicalPath
        val canPath = f.canonicalPath
        return if (canPath.startsWith(rootPath) && f.exists() && f.isFile) f else null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = resolveSafeFile(uri) ?: throw FileNotFoundException("Invalid path")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        val f = resolveSafeFile(uri) ?: return "*/*"
        return mimeFor(f)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols)
        val f = resolveSafeFile(uri) ?: return cursor
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

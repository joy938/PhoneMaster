package com.joy.phonemaster

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

data class SystemStats(
    val totalStorage: Long,
    val freeStorage: Long,
    val usedStorage: Long,
    val totalRam: Long,
    val availRam: Long
)

data class FolderUsage(
    val name: String,
    val path: String,
    val totalBytes: Long,
    val fileCount: Int
)

data class ScanResult(
    val emptyFolders: MutableList<File>,
    val junkFiles: MutableList<File>,
    val waSentFiles: MutableList<File>,
    val largeFiles: MutableList<File>,
    val duplicateGroups: MutableList<List<File>>,
    val folderUsages: List<FolderUsage>
)

object StorageScanner {

    private val JUNK_EXTS = setOf("tmp", "temp", "log", "exo", "bak", "chk")
    val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "flv")
    val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    val DOC_EXTS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "zip", "rar", "apk")

    fun getSystemStats(ctx: Context): SystemStats {
        val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
        val totalS = stat.totalBytes
        val freeS = stat.availableBytes
        val usedS = (totalS - freeS).coerceAtLeast(0L)

        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        return SystemStats(
            totalStorage = totalS,
            freeStorage = freeS,
            usedStorage = usedS,
            totalRam = mi.totalMem,
            availRam = mi.availMem
        )
    }

    fun scanAll(minLargeBytes: Long = 10L * 1024L * 1024L): ScanResult {
        val root = Environment.getExternalStorageDirectory()
        val emptyFolders = ArrayList<File>()
        val junkFiles = ArrayList<File>()
        val waSentFiles = ArrayList<File>()
        val largeFiles = ArrayList<File>()
        val sizeBuckets = HashMap<Long, MutableList<File>>()

        val folderSizes = HashMap<String, Long>()
        val folderCounts = HashMap<String, Int>()
        val rootPath = root.absolutePath

        fun topBucketFor(f: File): String {
            val rel = f.absolutePath.removePrefix(rootPath).trimStart('/')
            if (rel.isEmpty()) return "Root"
            val parts = rel.split('/')
            return if (parts[0] == "Android" && parts.size >= 3) {
                "Android/${parts[1]}/${parts[2]}"
            } else {
                parts[0]
            }
        }

        fun walk(dir: File, depth: Int) {
            val name = dir.name
            if (depth == 2 && dir.parentFile?.name == "Android" && (name == "data" || name == "obb")) {
                return
            }

            val children = dir.listFiles() ?: return
            if (children.isEmpty() && depth > 0 && name != "Android") {
                emptyFolders.add(dir)
                return
            }

            val normPath = dir.absolutePath.lowercase(Locale.US)
            val isThumbDir = name == ".thumbnails"
            val isWaSentDir = normPath.contains("whatsapp/media") && name.equals("Sent", ignoreCase = true)

            for (f in children) {
                if (f.isDirectory) {
                    walk(f, depth + 1)
                } else if (f.isFile) {
                    val len = f.length()
                    val ext = f.extension.lowercase(Locale.US)

                    val bucket = topBucketFor(f)
                    folderSizes[bucket] = (folderSizes[bucket] ?: 0L) + len
                    folderCounts[bucket] = (folderCounts[bucket] ?: 0) + 1

                    when {
                        isThumbDir || JUNK_EXTS.contains(ext) || ext == "apk" -> junkFiles.add(f)
                        isWaSentDir -> waSentFiles.add(f)
                    }

                    if (len >= minLargeBytes) {
                        largeFiles.add(f)
                    }

                    if (len >= 50 * 1024L) {
                        sizeBuckets.getOrPut(len) { ArrayList() }.add(f)
                    }
                }
            }
        }

        walk(root, 0)

        largeFiles.sortByDescending { it.length() }
        junkFiles.sortByDescending { it.length() }
        waSentFiles.sortByDescending { it.length() }

        val folderUsages = folderSizes.entries.map { (k, bytes) ->
            FolderUsage(
                name = k,
                path = "$rootPath/$k",
                totalBytes = bytes,
                fileCount = folderCounts[k] ?: 0
            )
        }.sortedByDescending { it.totalBytes }

        val duplicateGroups = ArrayList<List<File>>()
        for ((_, candidates) in sizeBuckets) {
            if (candidates.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (f in candidates) {
                val h = quickHash(f) ?: continue
                byHash.getOrPut(h) { ArrayList() }.add(f)
            }
            for ((_, grp) in byHash) {
                if (grp.size >= 2) {
                    grp.sortBy { it.lastModified() }
                    duplicateGroups.add(grp)
                }
            }
        }
        duplicateGroups.sortByDescending { it[0].length() * (it.size - 1) }

        return ScanResult(emptyFolders, junkFiles, waSentFiles, largeFiles, duplicateGroups, folderUsages)
    }

    private fun quickHash(file: File): String? {
        return try {
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { inp ->
                val size = file.length()
                if (size <= 128 * 1024L) {
                    var r: Int
                    while (inp.read(buf).also { r = it } > 0) {
                        md.update(buf, 0, r)
                    }
                } else {
                    val r1 = inp.read(buf)
                    if (r1 > 0) md.update(buf, 0, r1)
                    inp.skip((size / 2) - r1.coerceAtLeast(0))
                    val r2 = inp.read(buf)
                    if (r2 > 0) md.update(buf, 0, r2)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun formatSize(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }
}

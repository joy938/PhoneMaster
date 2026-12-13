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

data class ScanResult(
    val emptyFolders: MutableList<File>,
    val junkFiles: MutableList<File>,
    val waSentFiles: MutableList<File>,
    val largeFiles: MutableList<File>,
    val duplicateGroups: MutableList<List<File>>
)

object StorageScanner {

    private val JUNK_EXTS = setOf("tmp", "temp", "log", "exo", "bak", "chk")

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

    fun scanAll(minLargeBytes: Long = 20L * 1024L * 1024L): ScanResult {
        val root = Environment.getExternalStorageDirectory()
        val emptyFolders = ArrayList<File>()
        val junkFiles = ArrayList<File>()
        val waSentFiles = ArrayList<File>()
        val largeFiles = ArrayList<File>()
        val sizeBuckets = HashMap<Long, MutableList<File>>()

        fun walk(dir: File, depth: Int) {
            val name = dir.name
            // Skip Android/data & Android/obb to avoid slow/restricted loops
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

                    when {
                        isThumbDir || JUNK_EXTS.contains(ext) || ext == "apk" -> {
                            junkFiles.add(f)
                        }
                        isWaSentDir -> {
                            waSentFiles.add(f)
                        }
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

        // Find exact duplicates by MD5 among same-size files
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

        return ScanResult(emptyFolders, junkFiles, waSentFiles, largeFiles, duplicateGroups)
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
                    // Fast head + mid + tail fingerprint for large files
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

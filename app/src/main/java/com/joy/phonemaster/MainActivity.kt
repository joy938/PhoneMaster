package com.joy.phonemaster

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    private companion object {
        const val REQ_STORAGE = 200
    }

    private lateinit var tvStorageInfo: TextView
    private lateinit var storageProgress: ProgressBar
    private lateinit var tvRamInfo: TextView
    private lateinit var ramProgress: ProgressBar

    private lateinit var btnScan: Button
    private lateinit var tabButtons: List<Button>
    private lateinit var filterPanel: LinearLayout
    private lateinit var sizeFilterButtons: List<Button>
    private lateinit var typeFilterButtons: List<Button>

    private lateinit var tvTabSummary: TextView
    private lateinit var btnCleanTab: Button
    private lateinit var btnDeleteSelected: Button
    private lateinit var listContainer: LinearLayout


    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#0B1320"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#131E30"
    private fun cSub() = if (isLightTheme) "#F1F5F9" else "#0F172A"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#24324A"
    private fun cRowStroke() = if (isLightTheme) "#CBD5E1" else "#1E293B"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSubText() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cBody() = if (isLightTheme) "#334155" else "#CBD5E1"
    private fun cBlueTxt() = if (isLightTheme) "#2563EB" else "#93C5FD"
    private fun cAccent() = if (isLightTheme) "#0284C7" else "#38BDF8"
    private fun cGreen() = if (isLightTheme) "#059669" else "#34D399"
    private fun cRedSoft() = if (isLightTheme) "#FEE2E2" else "#450A0A"
    private fun cRedTxt() = if (isLightTheme) "#DC2626" else "#FCA5A5"

    private fun toggleTheme() {
        getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE).edit().putBoolean("is_light", !isLightTheme).apply()
        recreate()
    }

    private var scanResult: ScanResult? = null
    // 0=Large, 1=Folders, 2=Junk, 3=Dup, 4=WA Sent, 5=Empty
    private var activeTab = 0
    private var minSizeMb = 20
    private var activeType = 0 // 0=All, 1=Video, 2=Image, 3=Doc
    private val selectedFiles = LinkedHashSet<File>()
    private var isScanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar)
        super.onCreate(savedInstanceState)
        buildUi()
        refreshSystemStats()
        refreshTabStyles()
        refreshFilterStyles()
        if (hasStorageAccess()) {
            runScan()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSystemStats()
    }

    private fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(i)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            runScan()
        } else {
            Toast.makeText(this, "স্ক্যান করতে স্টোরেজ অনুমতি দিন", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshSystemStats() {
        val st = StorageScanner.getSystemStats(this)
        val sPct = if (st.totalStorage > 0) ((st.usedStorage * 100) / st.totalStorage).toInt() else 0
        tvStorageInfo.text = "ব্যবহৃত: ${StorageScanner.formatSize(st.usedStorage)} / ${StorageScanner.formatSize(st.totalStorage)}  •  খালি: ${StorageScanner.formatSize(st.freeStorage)}"
        storageProgress.progress = sPct

        val usedRam = (st.totalRam - st.availRam).coerceAtLeast(0L)
        val rPct = if (st.totalRam > 0) ((usedRam * 100) / st.totalRam).toInt() else 0
        tvRamInfo.text = "RAM: ${StorageScanner.formatSize(usedRam)} / ${StorageScanner.formatSize(st.totalRam)}  ($rPct%)"
        ramProgress.progress = rPct
    }

    private fun runScan() {
        if (!hasStorageAccess()) {
            requestStorageAccess()
            return
        }
        if (isScanning) return
        isScanning = true
        btnScan.isEnabled = false
        btnScan.text = "⏳ স্ক্যান চলছে..."
        selectedFiles.clear()
        updateMultiDeleteBtn()

        Thread {
            val res = StorageScanner.scanAll(10L * 1024L * 1024L)
            runOnUiThread {
                isScanning = false
                btnScan.isEnabled = true
                btnScan.text = "🔍 আবার স্ক্যান করুন"
                scanResult = res
                refreshSystemStats()
                renderActiveTab()
            }
        }.start()
    }

    private fun openFilePreview(file: File) {
        if (!file.exists()) {
            Toast.makeText(this, "ফাইলটি পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = LocalFileProvider.uriFor(file)
            val mime = LocalFileProvider.mimeFor(file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "ফাইল দেখুন"))
        } catch (_: Exception) {
            Toast.makeText(this, "এই ফাইল খোলার অ্যাপ পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshTabStyles() {
        tabButtons.forEachIndexed { idx, b ->
            val act = idx == activeTab
            b.background = roundBg(if (act) "#2563EB" else cSub(), 10, if (act) "#60A5FA" else cStroke())
            b.setTextColor(Color.parseColor(if (act) "#FFFFFF" else cSubText()))
        }
        filterPanel.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
    }

    private fun refreshFilterStyles() {
        val sizes = listOf(10, 20, 50, 100)
        sizeFilterButtons.forEachIndexed { idx, b ->
            val act = sizes[idx] == minSizeMb
            b.background = roundBg(if (act) "#0284C7" else cSub(), 8, if (act) "#38BDF8" else cStroke())
            b.setTextColor(Color.parseColor(if (act) "#FFFFFF" else cSubText()))
        }
        typeFilterButtons.forEachIndexed { idx, b ->
            val act = idx == activeType
            b.background = roundBg(if (act) "#059669" else cSub(), 8, if (act) "#34D399" else cStroke())
            b.setTextColor(Color.parseColor(if (act) "#FFFFFF" else cSubText()))
        }
    }

    private fun updateMultiDeleteBtn() {
        selectedFiles.removeAll { !it.exists() }
        if (selectedFiles.isEmpty()) {
            btnDeleteSelected.visibility = View.GONE
        } else {
            val total = selectedFiles.sumOf { it.length() }
            btnDeleteSelected.visibility = View.VISIBLE
            btnDeleteSelected.text = "🗑 নির্বাচিত মুছুন (${selectedFiles.size}টি • ${StorageScanner.formatSize(total)})"
        }
    }

    private fun renderActiveTab() {
        listContainer.removeAllViews()
        updateMultiDeleteBtn()
        val res = scanResult
        if (res == null) {
            tvTabSummary.text = "স্টোরেজ পরীক্ষা করতে উপরে স্ক্যান বাটনে চাপ দিন।"
            btnCleanTab.visibility = View.GONE
            return
        }

        when (activeTab) {
            0 -> {
                val minBytes = minSizeMb * 1024L * 1024L
                val filtered = res.largeFiles.filter { f ->
                    val sizeOk = f.length() >= minBytes
                    val ext = f.extension.lowercase(Locale.US)
                    val typeOk = when (activeType) {
                        1 -> StorageScanner.VIDEO_EXTS.contains(ext)
                        2 -> StorageScanner.IMAGE_EXTS.contains(ext)
                        3 -> StorageScanner.DOC_EXTS.contains(ext)
                        else -> true
                    }
                    sizeOk && typeOk
                }
                val total = filtered.sumOf { it.length() }
                tvTabSummary.text = "${minSizeMb} MB+ ফাইল: ${filtered.size}টি (${StorageScanner.formatSize(total)}) • ট্যাপ করলে প্লে/দেখাবে"
                btnCleanTab.visibility = View.GONE
                if (filtered.isEmpty()) {
                    listContainer.addView(makeText("এই ফিল্টারে কোনো বড় ফাইল নেই।", 12.5f, cGreen()))
                } else {
                    for (f in filtered.take(100)) {
                        listContainer.addView(selectableFileRow(f, StorageScanner.formatSize(f.length())) {
                            confirmAction("বড় ফাইলটি মুছবেন?", "${f.name} (${StorageScanner.formatSize(f.length())})") {
                                if (f.delete()) {
                                    res.largeFiles.remove(f)
                                    selectedFiles.remove(f)
                                    refreshSystemStats()
                                    renderActiveTab()
                                }
                            }
                        })
                    }
                }
            }
            1 -> {
                val folders = res.folderUsages
                tvTabSummary.text = "ফোল্ডার অনুযায়ী জায়গা খরচ (${folders.size}টি ফোল্ডার)"
                btnCleanTab.visibility = View.GONE
                for (fu in folders.take(50)) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = roundBg(cCard(), 12, cRowStroke())
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                    }
                    val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    left.addView(makeText("📁 ${fu.name}", 13.5f, cText(), bold = true))
                    left.addView(makeText("${fu.fileCount}টি ফাইল", 11f, cSubText()))
                    row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(makeText(StorageScanner.formatSize(fu.totalBytes), 13f, cAccent(), bold = true))
                    listContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
                }
            }
            2 -> {
                val list = res.junkFiles
                val total = list.sumOf { it.length() }
                tvTabSummary.text = "জাঙ্ক / পুরনো APK / থাম্বনেইল: ${list.size}টি (${StorageScanner.formatSize(total)})"
                btnCleanTab.visibility = if (list.isNotEmpty()) View.VISIBLE else View.GONE
                btnCleanTab.text = "🗑 সব জাঙ্ক ও APK মুছুন (${StorageScanner.formatSize(total)})"
                btnCleanTab.setOnClickListener {
                    confirmAction("সব জাঙ্ক ও APK মুছবেন?", "${list.size}টি ফাইল (${StorageScanner.formatSize(total)}) স্থায়ীভাবে মুছে যাবে।") {
                        var freed = 0L
                        for (f in list.toList()) {
                            val l = f.length()
                            if (f.delete()) freed += l
                        }
                        Toast.makeText(this, "${StorageScanner.formatSize(freed)} খালি হয়েছে", Toast.LENGTH_SHORT).show()
                        runScan()
                    }
                }
                if (list.isEmpty()) {
                    listContainer.addView(makeText("কোনো জাঙ্ক বা পুরনো APK পাওয়া যায়নি।", 12.5f, cGreen()))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(selectableFileRow(f, StorageScanner.formatSize(f.length())) {
                            confirmAction("ফাইলটি মুছবেন?", f.name) {
                                if (f.delete()) {
                                    list.remove(f)
                                    selectedFiles.remove(f)
                                    refreshSystemStats()
                                    renderActiveTab()
                                }
                            }
                        })
                    }
                }
            }
            3 -> {
                val groups = res.duplicateGroups
                val dupCount = groups.sumOf { it.size - 1 }
                val dupBytes = groups.sumOf { it[0].length() * (it.size - 1) }
                tvTabSummary.text = "ডুপ্লিকেট ফাইল: ${dupCount}টি বাড়তি কপি (${StorageScanner.formatSize(dupBytes)})"
                btnCleanTab.visibility = if (dupCount > 0) View.VISIBLE else View.GONE
                btnCleanTab.text = "🗑 সব বাড়তি কপি মুছুন (${StorageScanner.formatSize(dupBytes)})"
                btnCleanTab.setOnClickListener {
                    confirmAction("ডুপ্লিকেট কপি মুছবেন?", "প্রতিটি গ্রুপের ১টি মূল কপি রেখে বাকি ${dupCount}টি ডুপ্লিকেট (${StorageScanner.formatSize(dupBytes)}) মুছে যাবে।") {
                        var freed = 0L
                        for (grp in groups) {
                            for (i in 1 until grp.size) {
                                val f = grp[i]
                                val l = f.length()
                                if (f.delete()) freed += l
                            }
                        }
                        Toast.makeText(this, "${StorageScanner.formatSize(freed)} খালি হয়েছে", Toast.LENGTH_SHORT).show()
                        runScan()
                    }
                }
                if (groups.isEmpty()) {
                    listContainer.addView(makeText("কোনো ডুপ্লিকেট ফাইল পাওয়া যায়নি।", 12.5f, cGreen()))
                } else {
                    for (grp in groups.take(40)) {
                        val header = makeText("মূল: ${grp[0].name} (${StorageScanner.formatSize(grp[0].length())}) • ${grp.size}টি কপি", 12f, cAccent(), bold = true)
                        header.setOnClickListener { openFilePreview(grp[0]) }
                        listContainer.addView(header.apply { setPadding(0, dp(6), 0, dp(4)) })
                        for (i in 1 until grp.size) {
                            val dup = grp[i]
                            listContainer.addView(selectableFileRow(dup, StorageScanner.formatSize(dup.length())) {
                                confirmAction("ডুপ্লিকেট কপি মুছবেন?", dup.name) {
                                    if (dup.delete()) runScan()
                                }
                            })
                        }
                    }
                }
            }
            4 -> {
                val list = res.waSentFiles
                val total = list.sumOf { it.length() }
                tvTabSummary.text = "WhatsApp Sent মিডিয়া: ${list.size}টি (${StorageScanner.formatSize(total)})"
                btnCleanTab.visibility = if (list.isNotEmpty()) View.VISIBLE else View.GONE
                btnCleanTab.text = "🗑 সব WhatsApp Sent ফাইল মুছুন (${StorageScanner.formatSize(total)})"
                btnCleanTab.setOnClickListener {
                    confirmAction("WhatsApp Sent ফাইল মুছবেন?", "${list.size}টি ফাইল (${StorageScanner.formatSize(total)}) মুছে যাবে।") {
                        var freed = 0L
                        for (f in list.toList()) {
                            val l = f.length()
                            if (f.delete()) freed += l
                        }
                        Toast.makeText(this, "${StorageScanner.formatSize(freed)} খালি হয়েছে", Toast.LENGTH_SHORT).show()
                        runScan()
                    }
                }
                if (list.isEmpty()) {
                    listContainer.addView(makeText("WhatsApp Sent ফোল্ডারে কোনো ফাইল নেই।", 12.5f, cGreen()))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(selectableFileRow(f, StorageScanner.formatSize(f.length())) {
                            confirmAction("ফাইলটি মুছবেন?", f.name) {
                                if (f.delete()) {
                                    list.remove(f)
                                    selectedFiles.remove(f)
                                    refreshSystemStats()
                                    renderActiveTab()
                                }
                            }
                        })
                    }
                }
            }
            5 -> {
                val list = res.emptyFolders
                tvTabSummary.text = "খালি ফোল্ডার পাওয়া গেছে: ${list.size}টি"
                btnCleanTab.visibility = if (list.isNotEmpty()) View.VISIBLE else View.GONE
                btnCleanTab.text = "🗑 সব খালি ফোল্ডার মুছুন (${list.size}টি)"
                btnCleanTab.setOnClickListener {
                    confirmAction("সব খালি ফোল্ডার মুছবেন?", "${list.size}টি খালি ফোল্ডার মুছে যাবে।") {
                        var deleted = 0
                        for (f in list.toList()) {
                            if (f.exists() && f.isDirectory && (f.listFiles()?.isEmpty() == true) && f.delete()) {
                                deleted++
                            }
                        }
                        Toast.makeText(this, "${deleted}টি খালি ফোল্ডার মুছে ফেলা হয়েছে", Toast.LENGTH_SHORT).show()
                        runScan()
                    }
                }
                if (list.isEmpty()) {
                    listContainer.addView(makeText("কোনো খালি ফোল্ডার নেই।", 12.5f, cGreen()))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(simpleFolderRow(f) {
                            if (f.delete()) {
                                list.remove(f)
                                renderActiveTab()
                            }
                        })
                    }
                }
            }
        }
    }

    private fun shortPath(f: File): String {
        val rootPath = Environment.getExternalStorageDirectory().absolutePath
        return f.parentFile?.absolutePath?.removePrefix(rootPath)?.ifEmpty { "/" } ?: "/"
    }

    private fun confirmAction(title: String, msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("মুছুন") { _, _ -> onYes() }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun selectableFileRow(file: File, sizeLabel: String, onDelete: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(cCard(), 12, cRowStroke())
            setPadding(dp(6), dp(8), dp(8), dp(8))
        }

        val cb = CheckBox(this).apply {
            isChecked = selectedFiles.contains(file)
            setOnCheckedChangeListener { _, checked ->
                if (checked) selectedFiles.add(file) else selectedFiles.remove(file)
                updateMultiDeleteBtn()
            }
        }

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnClickListener { openFilePreview(file) }
        }
        center.addView(makeText(file.name, 13f, cText(), bold = true).apply { maxLines = 1 })
        center.addView(makeText("$sizeLabel  •  ${shortPath(file)}", 11f, cSubText()).apply { maxLines = 1 })

        val delBtn = Button(this).apply {
            text = "মুছুন"
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.parseColor(cRedTxt()))
            background = roundBg(cRedSoft(), 8)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onDelete() }
        }

        row.addView(cb)
        row.addView(center, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4); rightMargin = dp(6) })
        row.addView(delBtn)
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        return row
    }

    private fun simpleFolderRow(folder: File, onDelete: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(cCard(), 12, cRowStroke())
            setPadding(dp(12), dp(10), dp(10), dp(10))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(makeText(folder.name, 13f, cText(), bold = true).apply { maxLines = 1 })
        left.addView(makeText(shortPath(folder), 11f, cSubText()).apply { maxLines = 1 })

        val delBtn = Button(this).apply {
            text = "মুছুন"
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.parseColor(cRedTxt()))
            background = roundBg(cRedSoft(), 8)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onDelete() }
        }
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        row.addView(delBtn)
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        return row
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(cPage()))
            setPadding(dp(16), dp(24), dp(16), dp(12))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(makeText("🛡 Phone Master", 22f, cText(), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val btnTheme = Button(this).apply {
            text = if (isLightTheme) "🌙" else "☀️"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor(cText()))
            background = roundBg(cCard(), 10, cStroke())
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { toggleTheme() }
        }
        topRow.addView(btnTheme)
        root.addView(topRow)
        root.addView(makeText("হালকা ও অ্যাড-ফ্রি স্টোরেজ ক্লিনার", 12f, cSubText()).apply {
            setPadding(0, dp(2), 0, dp(10))
        })

        // Storage & RAM Dashboard Card
        val dashCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(cCard(), 18, cStroke())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        tvStorageInfo = makeText("স্টোরেজ হিসাব হচ্ছে...", 12.5f, cText(), bold = true)
        storageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        tvRamInfo = makeText("RAM হিসাব হচ্ছে...", 12f, cBlueTxt(), bold = true)
        ramProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        dashCard.addView(tvStorageInfo)
        dashCard.addView(storageProgress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5); bottomMargin = dp(8) })
        dashCard.addView(tvRamInfo)
        dashCard.addView(ramProgress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        root.addView(dashCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        btnScan = Button(this).apply {
            text = "🔍 স্টোরেজ স্ক্যান করুন"
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = roundBg("#2563EB", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { runScan() }
        }
        root.addView(btnScan, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // Tabs (scrollable)
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("বড় ফাইল", "ফোল্ডার", "জাঙ্ক/APK", "ডুপ্লিকেট", "WA Sent", "খালি")
        tabButtons = labels.mapIndexed { idx, lbl ->
            val b = Button(this).apply {
                text = lbl
                textSize = 12f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener {
                    activeTab = idx
                    selectedFiles.clear()
                    refreshTabStyles()
                    renderActiveTab()
                }
            }
            tabRow.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
            b
        }
        tabScroll.addView(tabRow)
        root.addView(tabScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        // Filters for Large Files Tab
        filterPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sizeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sizes = listOf(10, 20, 50, 100)
        sizeFilterButtons = sizes.mapIndexed { idx, mb ->
            val b = chipBtn("${mb} MB+") {
                minSizeMb = mb
                refreshFilterStyles()
                renderActiveTab()
            }
            sizeRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (idx < 3) rightMargin = dp(6) })
            b
        }
        val typeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val types = listOf("সব", "ভিডিও", "ছবি", "ডকুমেন্ট")
        typeFilterButtons = types.mapIndexed { idx, t ->
            val b = chipBtn(t) {
                activeType = idx
                refreshFilterStyles()
                renderActiveTab()
            }
            typeRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (idx < 3) rightMargin = dp(6) })
            b
        }
        filterPanel.addView(sizeRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        filterPanel.addView(typeRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        root.addView(filterPanel)

        tvTabSummary = makeText("স্ক্যান করে আপনার স্টোরেজ দেখুন।", 12f, cBody(), bold = true).apply {
            setPadding(0, 0, 0, dp(6))
        }
        root.addView(tvTabSummary)

        btnDeleteSelected = Button(this).apply {
            text = "নির্বাচিত মুছুন"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#B91C1C", 12)
            visibility = View.GONE
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener {
                val snapList = selectedFiles.toList()
                val total = snapList.sumOf { it.length() }
                confirmAction("নির্বাচিত ফাইল মুছবেন?", "${snapList.size}টি ফাইল (${StorageScanner.formatSize(total)}) স্থায়ীভাবে মুছে যাবে।") {
                    var freed = 0L
                    for (f in snapList) {
                        val l = f.length()
                        if (f.delete()) freed += l
                    }
                    Toast.makeText(this@MainActivity, "${StorageScanner.formatSize(freed)} খালি হয়েছে", Toast.LENGTH_SHORT).show()
                    runScan()
                }
            }
        }
        root.addView(btnDeleteSelected, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        btnCleanTab = Button(this).apply {
            text = "সব মুছুন"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#DC2626", 12)
            visibility = View.GONE
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        root.addView(btnCleanTab, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun chipBtn(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11.5f
        isAllCaps = false
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener { onClick() }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}

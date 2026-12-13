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
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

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
    private lateinit var tvTabSummary: TextView
    private lateinit var btnCleanTab: Button
    private lateinit var listContainer: LinearLayout

    private var scanResult: ScanResult? = null
    private var activeTab = 0 // 0=Empty, 1=Junk, 2=Large, 3=Dup, 4=WA Sent
    private var isScanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshSystemStats()
        refreshTabStyles()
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

        Thread {
            val res = StorageScanner.scanAll()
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

    private fun refreshTabStyles() {
        tabButtons.forEachIndexed { idx, b ->
            val act = idx == activeTab
            b.background = roundBg(if (act) "#2563EB" else "#0F172A", 10, if (act) "#60A5FA" else "#24324A")
            b.setTextColor(Color.parseColor(if (act) "#FFFFFF" else "#94A3B8"))
        }
    }

    private fun renderActiveTab() {
        listContainer.removeAllViews()
        val res = scanResult
        if (res == null) {
            tvTabSummary.text = "স্টোরেজ পরীক্ষা করতে উপরে স্ক্যান বাটনে চাপ দিন।"
            btnCleanTab.visibility = View.GONE
            return
        }

        when (activeTab) {
            0 -> {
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
                    listContainer.addView(makeText("কোনো খালি ফোল্ডার নেই।", 12.5f, "#34D399"))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(fileRow(f.name, shortPath(f), null) {
                            if (f.delete()) {
                                list.remove(f)
                                renderActiveTab()
                            }
                        })
                    }
                }
            }
            1 -> {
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
                    listContainer.addView(makeText("কোনো জাঙ্ক বা পুরনো APK পাওয়া যায়নি।", 12.5f, "#34D399"))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(fileRow(f.name, shortPath(f), StorageScanner.formatSize(f.length())) {
                            confirmAction("ফাইলটি মুছবেন?", f.name) {
                                if (f.delete()) {
                                    list.remove(f)
                                    refreshSystemStats()
                                    renderActiveTab()
                                }
                            }
                        })
                    }
                }
            }
            2 -> {
                val list = res.largeFiles
                val total = list.sumOf { it.length() }
                tvTabSummary.text = "২০ MB+ বড় ফাইল: ${list.size}টি (${StorageScanner.formatSize(total)})"
                btnCleanTab.visibility = View.GONE
                if (list.isEmpty()) {
                    listContainer.addView(makeText("২০ MB-এর বড় কোনো ফাইল নেই।", 12.5f, "#34D399"))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(fileRow(f.name, shortPath(f), StorageScanner.formatSize(f.length())) {
                            confirmAction("বড় ফাইলটি মুছবেন?", "${f.name} (${StorageScanner.formatSize(f.length())})") {
                                if (f.delete()) {
                                    list.remove(f)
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
                    listContainer.addView(makeText("কোনো ডুপ্লিকেট ফাইল পাওয়া যায়নি।", 12.5f, "#34D399"))
                } else {
                    for (grp in groups.take(40)) {
                        val header = makeText("মূল: ${grp[0].name} (${StorageScanner.formatSize(grp[0].length())}) • মোট ${grp.size}টি কপি", 12f, "#38BDF8", bold = true)
                        listContainer.addView(header.apply { setPadding(0, dp(6), 0, dp(4)) })
                        for (i in 1 until grp.size) {
                            val dup = grp[i]
                            listContainer.addView(fileRow("কপি: ${dup.name}", shortPath(dup), StorageScanner.formatSize(dup.length())) {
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
                    listContainer.addView(makeText("WhatsApp Sent ফোল্ডারে কোনো ফাইল নেই।", 12.5f, "#34D399"))
                } else {
                    for (f in list.take(80)) {
                        listContainer.addView(fileRow(f.name, shortPath(f), StorageScanner.formatSize(f.length())) {
                            confirmAction("ফাইলটি মুছবেন?", f.name) {
                                if (f.delete()) {
                                    list.remove(f)
                                    refreshSystemStats()
                                    renderActiveTab()
                                }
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

    private fun fileRow(title: String, sub: String, sizeLabel: String?, onDelete: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg("#0F172A", 12, "#1E293B")
            setPadding(dp(12), dp(10), dp(10), dp(10))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(makeText(title, 13f, "#F8FAFC", bold = true).apply { maxLines = 1 })
        val meta = if (sizeLabel != null) "$sizeLabel  •  $sub" else sub
        left.addView(makeText(meta, 11f, "#94A3B8").apply { maxLines = 1 })

        val delBtn = Button(this).apply {
            text = "মুছুন"
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundBg("#450A0A", 8)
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
            setBackgroundColor(Color.parseColor("#0B1320"))
            setPadding(dp(16), dp(24), dp(16), dp(12))
        }

        // Header
        root.addView(makeText("🛡 Phone Master", 22f, "#F8FAFC", bold = true))
        root.addView(makeText("হালকা ও অ্যাড-ফ্রি স্টোরেজ ক্লিনার", 12f, "#94A3B8").apply {
            setPadding(0, dp(2), 0, dp(12))
        })

        // Storage & RAM Dashboard Card
        val dashCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#131E30", 18, "#24324A")
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        tvStorageInfo = makeText("স্টোরেজ হিসাব হচ্ছে...", 12.5f, "#F8FAFC", bold = true)
        storageProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        tvRamInfo = makeText("RAM হিসাব হচ্ছে...", 12f, "#93C5FD", bold = true)
        ramProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        dashCard.addView(tvStorageInfo)
        dashCard.addView(storageProgress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(10) })
        dashCard.addView(tvRamInfo)
        dashCard.addView(ramProgress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        root.addView(dashCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Scan Button
        btnScan = Button(this).apply {
            text = "🔍 স্টোরেজ স্ক্যান করুন"
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = roundBg("#2563EB", 14)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            setOnClickListener { runScan() }
        }
        root.addView(btnScan, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Tabs
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("খালি", "জাঙ্ক/APK", "বড় ফাইল", "ডুপ্লিকেট", "WA Sent")
        tabButtons = labels.mapIndexed { idx, lbl ->
            val b = Button(this).apply {
                text = lbl
                textSize = 11f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    activeTab = idx
                    refreshTabStyles()
                    renderActiveTab()
                }
            }
            tabRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (idx < labels.size - 1) rightMargin = dp(5)
            })
            b
        }
        root.addView(tabRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        tvTabSummary = makeText("স্ক্যান করে আপনার স্টোরেজ দেখুন।", 12.5f, "#CBD5E1", bold = true).apply {
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(tvTabSummary)

        btnCleanTab = Button(this).apply {
            text = "সব মুছুন"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#DC2626", 12)
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        root.addView(btnCleanTab, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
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

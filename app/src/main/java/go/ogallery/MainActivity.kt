package go.ogallery

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import go.ogallery.databinding.ActivityMainBinding
import go.ogallery.databinding.ItemFolderBinding
import java.io.File
import java.util.concurrent.Executors

data class Video(val path: String, val name: String, val folder: String, val duration: Long, val date: Long, val size: Long, val id: Long = 0)
data class Folder(val name: String, val path: String, val videos: List<Video>)

class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: Prefs
    private var folders: List<Folder> = emptyList()
    private var current: Folder? = null
    private var prevFolder: Folder? = null
    private var lastRefresh = 0L
    private var allMode = false
    private var settingsSnapshot: String? = null
    private var savedScroll: android.os.Parcelable? = null
    private var permDeniedOnce = false
    private var firstLoad = true
    private val pool = Executors.newFixedThreadPool(3)
    private val qualityCache = java.util.concurrent.ConcurrentHashMap<String,String>()
    private var folderAdapter: FolderAdapter? = null
    private var videoAdapter: VideoAdapter? = null
    private var adapterViewList: Boolean? = null
    private var suppressSearch = false
    // Rename menunggu izin tulis sistem (createWriteRequest, request 78).
    private var pendingRenameVideo: Video? = null
    private var pendingRenameName: String? = null


    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.action == android.view.MotionEvent.ACTION_DOWN) {
            val focus = currentFocus
            if (focus is android.widget.EditText) {
                val rect = android.graphics.Rect()
                focus.getGlobalVisibleRect(rect)
                if (!rect.contains(ev.rawX.toInt(), ev.rawY.toInt())) {
                    focus.clearFocus()
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .hideSoftInputFromWindow(focus.windowToken, 0)
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        val isDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply { isAppearanceLightStatusBars = !isDark; isAppearanceLightNavigationBars = !isDark }
        prefs = Prefs(this)
        b.grid.layoutManager = GridLayoutManager(this, prefs.columns)
        var downY = 0f; var pulled = false
        b.grid.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downY = e.y; pulled = false }
                MotionEvent.ACTION_MOVE -> {
                    if (false && System.currentTimeMillis() - lastRefresh >= 1000 && !b.grid.canScrollVertically(-1) && e.y - downY > b.grid.height * 0.80f) {
                        if (b.refreshBar.visibility != View.VISIBLE) {
                            b.refreshBar.visibility = View.VISIBLE
                            b.refreshBar.alpha = 0f; b.refreshBar.translationY = -24f * resources.displayMetrics.density
                            b.refreshBar.animate().alpha(1f).translationY(0f).setDuration(250).start()
                        }
                        if (!pulled) {
                            pulled = true; lastRefresh = System.currentTimeMillis(); load()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!pulled) b.refreshBar.visibility = View.GONE }
            }
            false
        }
        androidx.recyclerview.widget.ItemTouchHelper(object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
            androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN or
            androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT, 0) {
            override fun isLongPressDragEnabled() = current == null && !allMode && b.grid.adapter is FolderAdapter && b.search.text.isNullOrEmpty()
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                if (!b.search.text.isNullOrEmpty()) return false // subset filter: jangan timpa urutan tersimpan
                val adapter = rv.adapter as? FolderAdapter ?: return false
                val from = vh.bindingAdapterPosition; val to = target.bindingAdapterPosition
                if (from < 0 || to < 0) return false
                java.util.Collections.swap(adapter.items, from, to)
                adapter.notifyItemMoved(from, to)
                prefs.folderOrder = adapter.items.joinToString("\n") { it.path }
                folders = adapter.items.toList()
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {}
        }).attachToRecyclerView(b.grid)
        b.btnShorts.setOnClickListener { startActivity(Intent(this, DoomscrollFolderActivity::class.java)) }
        b.btnMenu.setOnClickListener { showMenu(it) }
        b.btnAll.setOnClickListener {
            clearSearch()
            if (allMode) {
                allMode = false
                val pf = prevFolder
                if (pf != null) { current = pf; showVideos(pf.videos, pf.name) } else showFolders()
            } else { prevFolder = current; allMode = true; current = null; showVideos(folders.flatMap { it.videos }, "All videos") }
        }
        b.search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) { filter(e?.toString() ?: "") }
            override fun beforeTextChanged(a: CharSequence?, b1: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b1: Int, c: Int, d: Int) {}
        })
        b.empty.setOnClickListener { if (hasVideoPermission()) load() else requestVideoPermission() }
        if (hasVideoPermission()) load() else requestVideoPermission()
    }

    private fun videoPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    private fun hasVideoPermission(): Boolean =
        videoPermissions().any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    private fun requestVideoPermission() {
        // Ditolak permanen: requestPermissions tidak menampilkan dialog lagi, arahkan ke Settings.
        val perm = videoPermissions()[0]
        if (permDeniedOnce && !ActivityCompat.shouldShowRequestPermissionRationale(this, perm)) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName)))
            } catch (_: Exception) {}
        } else ActivityCompat.requestPermissions(this, videoPermissions(), 1)
    }
    private fun showPermissionDenied() {
        permDeniedOnce = true
        folders = emptyList(); current = null; allMode = false
        b.title.visibility = View.GONE
        showFolderItems(mutableListOf())
        b.empty.text = "Izin akses video ditolak. Ketuk untuk memberi izin."
        b.empty.visibility = View.VISIBLE
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r != 1) return
        if (g.any { it == PackageManager.PERMISSION_GRANTED }) { b.empty.text = "No videos"; load() }
        else showPermissionDenied()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77) {
            Toast.makeText(this, if (resultCode == RESULT_OK) "Deleted" else "Delete failed", Toast.LENGTH_SHORT).show()
            if (resultCode == RESULT_OK) load()
        }
        if (requestCode == 78) {
            val v = pendingRenameVideo; val name = pendingRenameName
            pendingRenameVideo = null; pendingRenameName = null
            if (resultCode == RESULT_OK && v != null && name != null) doRename(v, name, allowPermissionRequest = false)
            else Toast.makeText(this, "Rename dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        clearSearch()
        if (allMode && prevFolder != null) { allMode = false; current = prevFolder; showVideos(prevFolder!!.videos, prevFolder!!.name) }
        else if (current != null || allMode) { current = null; allMode = false; showFolders() }
        else super.onBackPressed()
    }

    private fun load() {
        // Parse cache + query MediaStore di background; render di main.
        // Satu task berurutan: cache render awal root, hasil query menimpa.
        pool.execute {
            val cached = prefs.cache
            if (cached.isNotEmpty()) {
                val fromCache = cached.lines().filter { it.contains("|") && File(it.substringAfterLast("|")).exists() }.groupBy { it.substringBeforeLast("|") }
                    .map { (folder, lines) ->
                        Folder(File(folder).name, folder, lines.map {
                            val parts = it.split("|")
                            Video(parts[1], File(parts[1]).name, folder, 0, 0, 0)
                        })
                    }
                if (fromCache.isNotEmpty()) runOnUiThread {
                    if (current == null && !allMode && b.search.text.isNullOrEmpty()) { folders = fromCache; showFolders() }
                }
            }
            val videos = queryVideos()
            val grouped = sortFolders(videos.groupBy { it.folder }.map { (path, v) -> Folder(File(path).name, path, sortVideos(v, folderSort(path), folderSortAsc(path))) })
            prefs.cache = videos.joinToString("\n") { it.folder + "|" + it.path }
            runOnUiThread {
                b.refreshBar.visibility = View.GONE
                folders = grouped
                val q = b.search.text?.toString() ?: ""
                when {
                    q.isNotEmpty() -> filter(q)
                    allMode -> showVideos(grouped.flatMap { it.videos }, "All videos")
                    current != null -> {
                        val updated = grouped.firstOrNull { it.path == current!!.path }
                        if (updated != null) { current = updated; showVideos(updated.videos, updated.name) }
                        else { current = null; showFolders() }
                    }
                    prefs.homeAll && firstLoad -> { allMode = true; showVideos(grouped.flatMap { it.videos }, "All videos") }
                    else -> showFolders()
                }
                firstLoad = false
            }
        }
    }

    private fun queryVideos(): List<Video> {
        val list = mutableListOf<Video>()
        if (!hasVideoPermission()) return list
        val cols = arrayOf(MediaStore.Video.Media.DATA, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.SIZE)
        try { contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null,
            MediaStore.Video.Media.DATE_MODIFIED + " DESC")?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(0) ?: continue
                if (!File(path).exists()) continue
                list.add(Video(path, c.getString(1) ?: File(path).name, File(path).parent ?: "",
                    c.getLong(3), c.getLong(4), c.getLong(5), c.getLong(2)))
            }
        } } catch (_: SecurityException) { return emptyList() }
        return list
    }

    // folderSorts: satu baris per folder "path\tmode\tasc" (asc 0/1).
    // Format lama "path\tmode" tetap terbaca, arahnya ikut global.
    private fun folderSortParts(path: String?): List<String>? {
        if (path == null) return null
        return prefs.folderSorts.lines().firstOrNull { it.substringBefore("\t") == path }
            ?.split("\t")?.drop(1)
    }
    private fun folderSort(path: String?): Int =
        folderSortParts(path)?.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 3) ?: prefs.sort
    private fun folderSortAsc(path: String?): Boolean =
        folderSortParts(path)?.getOrNull(1)?.let { it == "1" } ?: prefs.sortAsc
    private fun setFolderSort(path: String, mode: Int, asc: Boolean) {
        val map = prefs.folderSorts.lines().filter { it.contains("\t") }
            .associate { it.substringBefore("\t") to it.substringAfter("\t") }.toMutableMap()
        map[path] = mode.toString() + "\t" + if (asc) "1" else "0"
        prefs.folderSorts = map.entries.joinToString("\n") { it.key + "\t" + it.value }
    }
    private fun sortVideos(v: List<Video>, mode: Int = prefs.sort, asc: Boolean = prefs.sortAsc): List<Video> {
        val sorted = when (mode) {
            1 -> v.sortedBy { it.name.lowercase() }
            2 -> v.sortedByDescending { it.size }
            3 -> v.sortedByDescending { it.duration }
            else -> v.sortedByDescending { it.date }
        }
        return if (asc) sorted.reversed() else sorted
    }

    private fun sortFolders(f: List<Folder>): List<Folder> {
        val order = prefs.folderOrder.lines().filter { it.isNotEmpty() }
        if (order.isNotEmpty()) return f.sortedWith(compareBy({ order.indexOf(it.path).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.name.lowercase() }))
        val sorted = when (prefs.sort) {
        1 -> f.sortedBy { it.name.lowercase() }
        2 -> f.sortedByDescending { folder -> folder.videos.sumOf { it.size } }
        3 -> f.sortedByDescending { folder -> folder.videos.sumOf { it.duration } }
        else -> f.sortedByDescending { folder -> folder.videos.maxOfOrNull { it.date } ?: 0 }
        }
        return if (prefs.sortAsc) sorted.reversed() else sorted
    }

    private fun clearSearch() {
        if (!b.search.text.isNullOrEmpty()) { suppressSearch = true; b.search.setText(""); suppressSearch = false }
    }

    private fun filter(q: String) {
        if (suppressSearch) return
        if (current != null || allMode) {
            val base = current?.videos ?: folders.flatMap { it.videos }
            val f = if (q.isEmpty()) base else base.filter { it.name.contains(q, true) }
            showVideos(f, current?.name ?: "All videos")
            return
        }
        val f = if (q.isEmpty()) sortFolders(folders) else folders.filter { it.name.contains(q, true) }
        b.title.visibility = View.GONE
        b.empty.text = "No videos"
        b.empty.visibility = if (f.isEmpty()) View.VISIBLE else View.GONE
        showFolderItems(f.toMutableList())
    }

    // Adapter & layoutManager dipakai ulang; dibuat baru hanya bila mode list/grid berubah.
    private fun ensureLayout() {
        val lm = b.grid.layoutManager
        if (prefs.viewList) {
            // GridLayoutManager turunan LinearLayoutManager: cek Grid dulu, bukan Linear.
            if (lm == null || lm is GridLayoutManager)
                b.grid.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        } else if (lm is GridLayoutManager) {
            if (lm.spanCount != prefs.columns) lm.spanCount = prefs.columns
        } else b.grid.layoutManager = GridLayoutManager(this, prefs.columns)
        if (adapterViewList != prefs.viewList) { folderAdapter = null; videoAdapter = null; adapterViewList = prefs.viewList }
    }

    private fun showFolderItems(items: MutableList<Folder>) {
        ensureLayout()
        val a = folderAdapter
        if (a == null) { val na = FolderAdapter(items); folderAdapter = na; b.grid.adapter = na }
        else { a.items = items; if (b.grid.adapter !== a) b.grid.adapter = a; a.notifyDataSetChanged() }
    }

    private fun showFolders() {
        val restore = savedScroll; savedScroll = null
        b.title.visibility = View.GONE
        b.empty.text = "No videos"
        b.empty.visibility = if (folders.isEmpty()) View.VISIBLE else View.GONE
        showFolderItems(sortFolders(folders).toMutableList())
        if (restore != null) b.grid.post { b.grid.layoutManager?.onRestoreInstanceState(restore) }
    }

    private fun showVideos(videos: List<Video>, title: String) {
        b.title.text = title
        b.title.visibility = View.VISIBLE
        b.empty.text = "No videos"
        b.empty.visibility = if (videos.isEmpty()) View.VISIBLE else View.GONE
        ensureLayout()
        val items = sortVideos(videos, folderSort(current?.path), folderSortAsc(current?.path))
        val a = videoAdapter
        if (a == null) { val na = VideoAdapter(items); videoAdapter = na; b.grid.adapter = na }
        else { a.items = items; if (b.grid.adapter !== a) b.grid.adapter = a; a.notifyDataSetChanged() }
    }

    private fun play(videos: List<Video>, index: Int) {
        // Daftar path ditulis ke file internal, intent hanya membawa referensi+index:
        // menghindari TransactionTooLargeException di library besar, next/prev tetap utuh.
        val intent = Intent(this, PlayerActivity::class.java).putExtra("index", index)
        try {
            val f = File(cacheDir, "playlist.txt")
            f.writeText(videos.joinToString("\u0000") { it.path })
            intent.putExtra("playlistFile", f.absolutePath)
        } catch (_: Exception) {
            val from = minOf((index - 500).coerceAtLeast(0), (videos.size - 1000).coerceAtLeast(0))
            val window = videos.subList(from, minOf(videos.size, from + 1000))
            intent.putStringArrayListExtra("paths", ArrayList(window.map { it.path }))
            intent.putExtra("index", index - from)
        }
        startActivity(intent)
    }

    private fun showRoundedMenu(anchor: View, items: List<Pair<String, () -> Unit>>, dark: Boolean = false) { M3Menu.show(this, anchor, items, dark) }
    private fun showMenu(anchor: View) {
        val titles = mutableListOf("Refresh", "Sort by")
        if (current != null) titles.add("Hide folder thumbnail: " + if (prefs.hiddenThumbFolders.lines().contains(current!!.path)) "On" else "Off")
        titles.add("Settings")
        showRoundedMenu(anchor, titles.map { title -> title to { onMenuTitle(title) } })
    }
    private fun onMenuTitle(title: String) {
            when (title) {
                "Sort by" -> {
                    val items = arrayOf("Date", "Name", "Size", "Duration")
                    val pairs = arrayOf(arrayOf("Newest","Oldest"), arrayOf("A to Z","Z to A"), arrayOf("Largest","Smallest"), arrayOf("Longest","Shortest"))
                    var onlyThis = current != null
                    var selectedSort = folderSort(current?.path)
                    var selectedAsc = folderSortAsc(current?.path)
                    val radioButtons = mutableListOf<android.widget.RadioButton>()
                    val pillButtons = mutableListOf<com.google.android.material.button.MaterialButton>()
                    fun refreshList() {
                        if (allMode) showVideos(folders.flatMap { it.videos }, "All videos")
                        else if (current != null) showVideos(current!!.videos, current!!.name)
                        else showFolders()
                    }
                    fun persistSort() {
                        if (onlyThis && current != null) setFolderSort(current!!.path, selectedSort, selectedAsc)
                        else { prefs.sort = selectedSort; prefs.sortAsc = selectedAsc; prefs.folderSorts = ""; prefs.folderOrder = "" }
                    }
                    fun updateSortRows() {
                        radioButtons.forEachIndexed { idx, rb -> rb.isChecked = (idx == selectedSort) }
                        pillButtons.forEachIndexed { idx, pill ->
                            val active = idx == selectedSort
                            pill.text = pairs[idx][if (selectedAsc) 1 else 0]
                            pill.isEnabled = active
                            pill.alpha = if (active) 1f else 0.55f
                            pill.setTextColor(if (active) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#333333"))
                            pill.backgroundTintList = android.content.res.ColorStateList.valueOf(
                                android.graphics.Color.parseColor(if (active) "#2196F3" else "#E0E2E8"))
                        }
                    }
                    val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
                    val group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    items.forEachIndexed { i, name ->
                        val rowLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0,8,0,8) }
                        val radio = android.widget.RadioButton(this).apply {
                            id = android.view.View.generateViewId(); text = name
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            setOnClickListener { selectedSort = i; persistSort(); updateSortRows(); refreshList() }
                        }
                        radioButtons.add(radio); rowLayout.addView(radio)
                        val pill = com.google.android.material.button.MaterialButton(this).apply {
                            maxLines = 1; ellipsize = null; setPadding(14,6,14,6)
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            setOnClickListener {
                                if (i != selectedSort) return@setOnClickListener
                                selectedAsc = !selectedAsc; persistSort(); updateSortRows(); refreshList()
                            }
                        }
                        pillButtons.add(pill); rowLayout.addView(pill)
                        group.addView(rowLayout)
                    }
                    updateSortRows()
                    layout.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.END; addView(Switch(this@MainActivity).apply {
                        text = "Only this folder"; isChecked = onlyThis; isEnabled = current != null
                        setOnCheckedChangeListener { _, c ->
                            onlyThis = c
                            selectedSort = if (c) folderSort(current?.path) else prefs.sort
                            selectedAsc = if (c) folderSortAsc(current?.path) else prefs.sortAsc
                            updateSortRows()
                        }
                    }) })
                    layout.addView(group)
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Sort by").setView(layout).show()
                }
                "Change view type" -> {
                val opts = arrayOf("List", "Columns")
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Change view type").setSingleChoiceItems(opts, if (prefs.viewList) 0 else 1) { d, which -> d.dismiss()
                    when (which) {
                        0 -> { prefs.viewList = true; showFolders() }
                        else -> { val items = arrayOf("2 columns","3 columns","4 columns","5 columns","6 columns","7 columns","8 columns"); com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Columns").setSingleChoiceItems(items, prefs.columns - 2) { d, i -> prefs.columns = i + 2; prefs.viewList = false; showFolders(); d.dismiss() }.show() }
                    }
                }.show()
            }
            "Columns" -> {
                    val items = arrayOf("2 columns", "3 columns", "4 columns", "5 columns", "6 columns", "7 columns", "8 columns")
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Change view type")
                        .setSingleChoiceItems(items, prefs.columns - 2) { d, i ->
                            prefs.columns = i + 2
                            val glm = b.grid.layoutManager as? GridLayoutManager
                            if (glm != null) glm.spanCount = prefs.columns
                            else b.grid.layoutManager = GridLayoutManager(this, prefs.columns)
                            d.dismiss()
                        }.show()
                }
                "Hide folder thumbnail: On", "Hide folder thumbnail: Off" -> {
                    val path = current!!.path
                    val set = prefs.hiddenThumbFolders.lines().filter { it.isNotEmpty() }.toMutableSet()
                    if (set.contains(path)) set.remove(path) else set.add(path)
                    prefs.hiddenThumbFolders = set.joinToString("\n")
                }
                "Refresh" -> load()
                "Settings" -> { settingsSnapshot = "${prefs.theme}|${prefs.homeAll}|${prefs.viewList}|${prefs.sort}|${prefs.sortAsc}|${prefs.folderSorts}"; startActivity(android.content.Intent(this, SettingsActivity::class.java)) }
            }
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 32, 48, 16) }
        val pad = (10 * resources.displayMetrics.density).toInt()
        fun divider() { layout.addView(android.view.View(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 1)
            setBackgroundColor(android.graphics.Color.argb(40, 128, 128, 128))
        }) }
        val rowViews = mutableMapOf<String, TextView>()
        fun row(label: String, value: String = "", click: () -> Unit) { val tv = TextView(this).apply {
            text = if (value.isEmpty()) label else label + "\n" + value
            textSize = 16f; setPadding(0, pad, 0, pad); gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (52 * resources.displayMetrics.density).toInt()
            setOnClickListener { click() }
        }; rowViews[label] = tv; layout.addView(tv) }
        fun sw(label: String, checked: Boolean, change: (Boolean) -> Unit) { layout.addView(Switch(this).apply {
            text = label; textSize = 16f; isChecked = checked; setPadding(0, pad, 0, pad); gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (52 * resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _, c -> change(c) }
        }) }
        row("Theme", arrayOf("System", "Light", "Dark")[prefs.theme]) { com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Theme").setSingleChoiceItems(arrayOf("System","Light","Dark"), prefs.theme) { d, j -> prefs.theme = j; rowViews["Theme"]?.text = "Theme\n" + arrayOf("System","Light","Dark")[j]; androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(when(j){1->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;2->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;else->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM}); d.dismiss() }.show() }
        row("Home screen", if (prefs.homeAll) "All media" else "Folders") { com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Home screen").setSingleChoiceItems(arrayOf("Folders","All media"), if (prefs.homeAll) 1 else 0) { d, j -> prefs.homeAll = j == 1; rowViews["Home screen"]?.text = "Home screen\n" + if (prefs.homeAll) "All media" else "Folders"; d.dismiss() }.show() }
        row("Sort", arrayOf("Date", "Name", "Size", "Duration")[prefs.sort]) { com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Sort").setSingleChoiceItems(arrayOf("Date","Name","Size","Duration"), prefs.sort) { d, i -> prefs.sort = i; prefs.folderSorts = ""; prefs.folderOrder = ""; rowViews["Sort"]?.text = "Sort\n" + arrayOf("Date","Name","Size","Duration")[i]; d.dismiss() }.show() }
        divider()
        row("Decoder bawaan", when(prefs.defaultDecoder){"hw"->"HW Direct";"sw"->"SW";else->"HW Copy"}) { com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Decoder bawaan").setSingleChoiceItems(arrayOf("HW Direct","HW Copy","SW"), listOf("hw","hw_plus","sw").indexOf(prefs.defaultDecoder)) { d, j -> prefs.defaultDecoder = listOf("hw","hw_plus","sw")[j]; rowViews["Decoder bawaan"]?.text = "Decoder bawaan\n" + arrayOf("HW Direct","HW Copy","SW")[j]; d.dismiss() }.show() }
        row("Double tap seek", prefs.tapSeconds.toString() + " seconds") { com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Double tap seek").setSingleChoiceItems(arrayOf("5","10","15","30","60"), listOf(5,10,15,30,60).indexOf(prefs.tapSeconds).coerceAtLeast(0)) { d, j -> prefs.tapSeconds = listOf(5,10,15,30,60)[j]; rowViews["Double tap seek"]?.text = "Double tap seek\n" + prefs.tapSeconds + " seconds"; d.dismiss() }.show() }
        divider()
        sw("Immersive view", prefs.immersive) { prefs.immersive = it }
        sw("Background play", prefs.backgroundPlay) { prefs.backgroundPlay = it }
        sw("Hide gradient (top & bottom)", prefs.hideFade) { prefs.hideFade = it }
        sw("Hold sides for 2x", prefs.holdSpeed) { prefs.holdSpeed = it }
        sw("Tap sides for next/prev", prefs.tapSide) { prefs.tapSide = it }
        sw("Swipe volume & brightness", prefs.swipeVolumeBrightness) { prefs.swipeVolumeBrightness = it }
        divider()
        sw("Crash log", prefs.crashLog) { prefs.crashLog = it }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Settings").setView(ScrollView(this).apply { addView(layout) }).setPositiveButton("Oke", null).show()
    }
    private fun showAbout() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 32, 48, 16) }
        layout.addView(TextView(this).apply { text = "Version " + (try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }); textSize = 16f })
        layout.addView(Switch(this).apply {
            text = "Crash log"; isChecked = prefs.crashLog
            minimumHeight = (52 * resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _, c -> prefs.crashLog = c }
        })
        val f = File(getExternalFilesDir(null), "crash/crash.txt")
        layout.addView(TextView(this).apply {
            text = if (f.exists()) f.readText().takeLast(4000) else "No crash recorded."; textSize = 12f
        })
        layout.addView(com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Export log"; isAllCaps = false
            cornerRadius = (24 * resources.displayMetrics.density).toInt()
            setOnClickListener {
                val text = if (f.exists()) f.readText() else "No crash recorded."
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "G'O Gallery crash log")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(send, "Export log"))
            }
        })
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("About")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun thumbFolder(videos: List<Video>, iv: ImageView) {
        val first = videos.firstOrNull() ?: return
        thumb(first, iv)
        // Fallback hanya bila holder masih menampilkan folder yang sama (tag belum berubah).
        iv.postDelayed({ if (iv.tag == first.path && iv.drawable == null && videos.size > 1) thumb(videos[1], iv) }, 1500)
        iv.postDelayed({ if (iv.tag == first.path && iv.drawable == null && videos.size > 2) thumb(videos[2], iv) }, 3000)
    }

    private fun scaleThumb(frame: Bitmap): Bitmap {
        val sc = minOf(1f, 320f / maxOf(frame.width, frame.height))
        if (sc >= 1f) return frame
        val scaled = Bitmap.createScaledBitmap(frame, maxOf(1, (frame.width * sc).toInt()), maxOf(1, (frame.height * sc).toInt()), true)
        if (scaled !== frame) frame.recycle() // frame 4K full-res jangan ditahan
        return scaled
    }
    private fun thumb(video: Video, iv: ImageView) {
        iv.tag = video.path; ThumbCache.memory.get(ThumbCache.key(video.path, video.date, video.size))?.let { iv.setImageBitmap(it); return }
        iv.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 12f * resources.displayMetrics.density)
            }
        }
        iv.clipToOutline = true
        pool.execute {
            val bmp: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= 29 && video.id > 0) {
                    contentResolver.loadThumbnail(
                        android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, video.id),
                        android.util.Size(320, 320), null)
                } else {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(video.path)
                        (r.getFrameAtTime(1000000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0L))?.let { scaleThumb(it) }
                    } finally { try { r.release() } catch (_: Exception) {} }
                }
            } catch (_: Exception) { null } ?: try {
                val key = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((video.path + "|" + video.date + "|" + video.size).toByteArray())
                    .joinToString("") { "%02x".format(it) }.take(32)
                val cacheFile = java.io.File(cacheDir, "thumbs/v3_" + key + ".jpg")
                if (cacheFile.exists()) android.graphics.BitmapFactory.decodeFile(cacheFile.absolutePath)
                else {
                    val r = MediaMetadataRetriever()
                    val scaled = try {
                        r.setDataSource(video.path)
                        r.getFrameAtTime(0)?.let { scaleThumb(it) }
                    } finally { try { r.release() } catch (_: Exception) {} }
                    scaled?.also {
                        cacheFile.parentFile?.mkdirs()
                        cacheFile.outputStream().use { out -> it.compress(Bitmap.CompressFormat.JPEG, 85, out) }
                        pruneThumbDiskCache(cacheFile.parentFile)
                    }
                }
            } catch (_: Exception) { null }
            if (bmp != null) ThumbCache.memory.put(ThumbCache.key(video.path, video.date, video.size), bmp)
            runOnUiThread { if (iv.tag == video.path && bmp != null) iv.setImageBitmap(bmp) }
        }
    }

    private fun pruneThumbDiskCache(dir: java.io.File?) {
        try {
            val files = dir?.listFiles() ?: return
            if (files.size > 300) files.sortedBy { it.lastModified() }.take(files.size - 250).forEach { it.delete() }
        } catch (_: Exception) {}
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) ThumbCache.memory.evictAll()
        else if (level >= TRIM_MEMORY_RUNNING_LOW) ThumbCache.memory.trimToSize(ThumbCache.memory.maxSize() / 2)
    }

    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    override fun onResume() { super.onResume()
        if (permDeniedOnce && hasVideoPermission()) { permDeniedOnce = false; b.empty.text = "No videos"; load() }
        val snap = settingsSnapshot; if (snap != null) { val now = "${prefs.theme}|${prefs.homeAll}|${prefs.viewList}|${prefs.sort}|${prefs.sortAsc}|${prefs.folderSorts}"; if (now != snap) load(); settingsSnapshot = null } }
    inner class FolderAdapter(var items: MutableList<Folder>) : RecyclerView.Adapter<FolderAdapter.H>() {
        inner class H(val bind: ItemFolderBinding) : RecyclerView.ViewHolder(bind.root)
        override fun onCreateViewHolder(p: ViewGroup, t: Int): H {
            val layout = if (prefs.viewList) R.layout.item_folder_list else R.layout.item_folder
            return H(ItemFolderBinding.bind(layoutInflater.inflate(layout, p, false)))
        }
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: H, i: Int) {
            val f = items[i]
            if (prefs.viewList) {
                h.bind.name.text = "${f.name} (${f.videos.size})"
                h.bind.count.text = f.path.substringBeforeLast('/') + "/"
            } else {
                h.bind.name.text = f.name
                h.bind.duration.visibility = View.GONE; h.bind.count.visibility = View.VISIBLE; h.bind.count.text = f.videos.size.toString()
            }
            h.bind.thumb.setImageBitmap(null)
            if (!prefs.hiddenThumbFolders.lines().contains(f.path)) thumbFolder(f.videos.take(3), h.bind.thumb)
            h.bind.root.setOnClickListener { savedScroll = b.grid.layoutManager?.onSaveInstanceState(); clearSearch(); current = f; showVideos(f.videos, f.name) }
        }
    }

    inner class VideoAdapter(var items: List<Video>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        inner class H(val bind: ItemFolderBinding) : RecyclerView.ViewHolder(bind.root)
        inner class HL(val bind: go.ogallery.databinding.ItemVideoListBinding) : RecyclerView.ViewHolder(bind.root)
        override fun getItemViewType(i: Int) = if (prefs.viewList) 1 else 0
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder =
            if (t == 1) HL(go.ogallery.databinding.ItemVideoListBinding.inflate(layoutInflater, p, false))
            else H(ItemFolderBinding.inflate(layoutInflater, p, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val v = items[i]
            val sec = v.duration / 1000
            val dur = when { sec >= 3600 -> "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60); sec > 0 -> "%d:%02d".format(sec / 60, sec % 60); else -> "" }
            if (h is HL) {
                h.bind.name.text = v.name
                h.bind.duration.text = dur
                val mb = v.size / 1024.0 / 1024.0
                val date = java.text.SimpleDateFormat("d MMM", java.util.Locale.ENGLISH).format(java.util.Date(v.date * 1000))
                h.bind.meta.text = "%.1f MB  •  %s".format(mb, date)
                h.bind.thumb.setImageBitmap(null); thumb(v, h.bind.thumb); bindBadges(v, h.bind.quality)
                h.bind.root.setOnClickListener { play(items, i) }
                h.bind.root.setOnLongClickListener { longPressVideo(v); true }
            } else if (h is H) {
                h.bind.name.text = v.name
                h.bind.count.visibility = View.GONE; h.bind.duration.visibility = View.VISIBLE; h.bind.duration.text = dur
                h.bind.thumb.setImageBitmap(null); thumb(v, h.bind.thumb); bindBadges(v, h.bind.quality)
                h.bind.root.setOnClickListener { play(items, i) }
                h.bind.root.setOnLongClickListener { longPressVideo(v); true }
            }
        }
    }

    private fun bindBadges(v: Video, q: TextView) {
        q.tag = v.path
        q.visibility = View.GONE
        val cachedQ = qualityCache[v.path]
        if (cachedQ != null) { q.text = cachedQ; q.visibility = if (cachedQ.isEmpty()) View.GONE else View.VISIBLE; return }
        pool.execute {
            var quality = ""
            val r = android.media.MediaMetadataRetriever()
            try { r.setDataSource(v.path)
                val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                // Sisi pendek: portrait 720x1280 terbaca 720p, bukan 1080p.
                val s = if (w > 0 && h > 0) minOf(w, h) else maxOf(w, h)
                quality = when { s >= 2000 -> "2160p"; s >= 1400 -> "1440p"; s >= 1000 -> "1080p"; s >= 700 -> "720p"; s >= 460 -> "480p"; s > 0 -> s.toString() + "p"; else -> "" }
            } catch (_: Exception) {} finally { try { r.release() } catch (_: Exception) {} }
            if (qualityCache.size > 500) qualityCache.clear()
            qualityCache[v.path] = quality
            runOnUiThread { if (q.tag == v.path) { q.text = quality; q.visibility = if (quality.isEmpty()) View.GONE else View.VISIBLE } }
        }
    }
    private fun longPressVideo(v: Video) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle(v.name)
            .setItems(arrayOf("Rename", "Delete")) { _, which ->
                if (which == 1) confirmDelete(v) else {
                    val input = android.widget.EditText(this).apply { setText(v.name); setSelection(v.name.lastIndexOf('.').coerceAtLeast(0)) }
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Rename").setView(input)
                        .setPositiveButton("Rename") { _, _ ->
                            var newName = input.text.toString().trim()
                            val ext = v.name.substringAfterLast('.', "")
                            if (ext.isNotEmpty() && !newName.contains('.')) newName += "." + ext
                            when {
                                newName.isEmpty() || newName == "." || newName == ".." ||
                                    newName.contains('/') || newName.contains('\\') ->
                                    Toast.makeText(this, "Nama tidak valid", Toast.LENGTH_SHORT).show()
                                newName == v.name -> {}
                                else -> doRename(v, newName, allowPermissionRequest = true)
                            }
                        }.setNegativeButton("Cancel", null).show()
                }
            }.show()
    }
    // Rename lewat MediaStore: scoped storage menolak File.renameTo() untuk
    // media bukan milik aplikasi, tapi update DISPLAY_NAME membuat sistem
    // yang me-rename file fisiknya. File bukan milik aplikasi butuh izin
    // tulis sekali lewat dialog sistem (createWriteRequest API 30+,
    // RecoverableSecurityException di API 29); sesudah diizinkan update diulangi.
    private fun doRename(v: Video, newName: String, allowPermissionRequest: Boolean) {
        pool.execute {
            val old = File(v.path); val dest = File(old.parentFile, newName)
            fun fail(msg: String) = runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            if (dest.exists() && !dest.absolutePath.equals(old.absolutePath, ignoreCase = true)) {
                fail("Rename failed: nama sudah dipakai"); return@execute
            }
            var id = v.id
            if (id <= 0) try {
                contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
                    MediaStore.Video.Media.DATA + "=?", arrayOf(v.path), null)?.use { c -> if (c.moveToFirst()) id = c.getLong(0) }
            } catch (_: Exception) {}
            if (Build.VERSION.SDK_INT < 29 || id <= 0) {
                // API lama / file tidak terindeks MediaStore: renameTo langsung.
                val ok = try { old.renameTo(dest) } catch (_: Exception) { false }
                if (ok) {
                    try {
                        val values = android.content.ContentValues().apply {
                            put(MediaStore.Video.Media.DATA, dest.absolutePath)
                            put(MediaStore.Video.Media.DISPLAY_NAME, newName)
                        }
                        if (id > 0) contentResolver.update(
                            android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id), values, null, null)
                        else contentResolver.update(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values,
                            MediaStore.Video.Media.DATA + "=?", arrayOf(v.path))
                    } catch (_: Exception) {}
                    android.media.MediaScannerConnection.scanFile(this, arrayOf(dest.absolutePath), null, null)
                    runOnUiThread { Toast.makeText(this, "Renamed", Toast.LENGTH_SHORT).show(); load() }
                } else fail("Rename failed")
                return@execute
            }
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
            try {
                val values = android.content.ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, newName) }
                val rows = contentResolver.update(uri, values, null, null)
                if (rows > 0) runOnUiThread { Toast.makeText(this, "Renamed", Toast.LENGTH_SHORT).show(); load() }
                else fail("Rename failed")
            } catch (e: SecurityException) {
                if (!allowPermissionRequest) { fail("Rename failed: izin ditolak"); return@execute }
                runOnUiThread {
                    pendingRenameVideo = v; pendingRenameName = newName
                    try {
                        val sender = if (Build.VERSION.SDK_INT >= 30)
                            MediaStore.createWriteRequest(contentResolver, listOf(uri)).intentSender
                        else recoverableSender(e) ?: throw e
                        startIntentSenderForResult(sender, 78, null, 0, 0, 0)
                    } catch (_: Exception) {
                        pendingRenameVideo = null; pendingRenameName = null
                        Toast.makeText(this, "Rename failed: izin ditolak", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                fail("Rename failed" + (e.message?.let { ": $it" } ?: ""))
            }
        }
    }

    // RecoverableSecurityException baru ada di API 29; ambil intentSender-nya
    // via refleksi agar class-nya tidak dirujuk langsung di API lebih lama.
    private fun recoverableSender(e: SecurityException): android.content.IntentSender? = try {
        if (e.javaClass.name != "android.app.RecoverableSecurityException") null
        else {
            val action = e.javaClass.getMethod("getUserAction").invoke(e)
            val intent = action.javaClass.getMethod("getActionIntent").invoke(action) as android.app.PendingIntent
            intent.intentSender
        }
    } catch (_: Exception) { null }

    private fun confirmDelete(v: Video) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Delete video?").setMessage(v.name)
            .setPositiveButton("Delete") { _, _ ->
                if (Build.VERSION.SDK_INT >= 30) {
                    pool.execute {
                        var id = v.id
                        if (id <= 0) {
                            contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID), MediaStore.Video.Media.DATA + "=?", arrayOf(v.path), null)?.use { c -> if (c.moveToFirst()) id = c.getLong(0) }
                        }
                        runOnUiThread {
                            if (id > 0) {
                                val uri = android.content.ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                                try {
                                    startIntentSenderForResult(MediaStore.createDeleteRequest(contentResolver, listOf(uri)).intentSender, 77, null, 0, 0, 0)
                                } catch (_: Exception) { Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show() }
                            } else Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    pool.execute {
                        val ok = try { File(v.path).delete() } catch (_: Exception) { false }
                        try { contentResolver.delete(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.DATA + "=?", arrayOf(v.path)) } catch (_: Exception) {}
                        runOnUiThread { Toast.makeText(this, if (ok) "Deleted" else "Delete failed", Toast.LENGTH_SHORT).show(); load() }
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }
}

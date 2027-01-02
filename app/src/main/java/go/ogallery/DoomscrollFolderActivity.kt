package go.ogallery

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import go.ogallery.databinding.ActivityMainBinding
import go.ogallery.databinding.ItemFolderBinding
import java.io.File
import java.util.concurrent.Executors

class DoomscrollFolderActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: Prefs
    private var folders: List<Folder> = emptyList()
    private val pool = Executors.newFixedThreadPool(3)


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
        b.btnShorts.visibility = View.GONE
        b.btnAll.visibility = View.GONE
        b.search.hint = "Search Doomscroll folders"
        b.title.visibility = View.GONE
        b.grid.layoutManager = if (prefs.viewList) LinearLayoutManager(this) else GridLayoutManager(this, prefs.columns)
        b.btnMenu.setOnClickListener { anchor ->
            M3Menu.show(this, anchor, listOf("Sort by" to {
                var selectedSort = prefs.sort.coerceIn(0, 3)
                var selectedAsc = prefs.sortAsc
                val radioButtons = mutableListOf<android.widget.RadioButton>()
                val pillButtons = mutableListOf<com.google.android.material.button.MaterialButton>()
                fun updateSortRows() {
                    radioButtons.forEachIndexed { idx, rb -> rb.isChecked = idx == selectedSort }
                    pillButtons.forEachIndexed { idx, pill ->
                        SortUi.stylePill(pill, idx == selectedSort, SortUi.pairs[idx][if (selectedAsc) 1 else 0])
                    }
                }
                val layout = SortUi.body(this)
                SortUi.names.forEachIndexed { i, name ->
                    val pill = SortUi.pill(this).apply {
                        setOnClickListener {
                            if (i != selectedSort) return@setOnClickListener
                            selectedAsc = !selectedAsc; prefs.sortAsc = selectedAsc
                            updateSortRows(); showFolders(folders)
                        }
                    }
                    pillButtons.add(pill)
                    val (rowLayout, radio) = SortUi.row(this, name, pill) {
                        selectedSort = i
                        prefs.sort = i; prefs.sortAsc = selectedAsc; prefs.folderSorts = ""; prefs.folderOrder = ""
                        updateSortRows(); showFolders(folders)
                    }
                    radioButtons.add(radio); layout.addView(rowLayout)
                }
                updateSortRows()
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setCustomTitle(SortUi.titleRow(this, "Sort by"))
                    .setView(layout).show()
            }))
        }
        b.search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                val q = e?.toString() ?: ""
                showFolders(if (q.isEmpty()) folders else folders.filter { it.name.contains(q, true) })
            }
            override fun beforeTextChanged(a: CharSequence?, b1: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b1: Int, c: Int, d: Int) {}
        })
        load()
    }

    private fun load() {
        pool.execute {
            val videos = queryVideos()
            val grouped = videos.groupBy { it.folder }
                .map { (path, v) -> Folder(File(path).name, path, v) }
            runOnUiThread {
                folders = grouped
                showFolders(grouped)
            }
        }
    }

    private fun queryVideos(): List<Video> {
        val list = mutableListOf<Video>()
        val cols = arrayOf(
            MediaStore.Video.Media.DATA, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.SIZE
        )
        try { contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null,
            MediaStore.Video.Media.DATE_MODIFIED + " DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(0) ?: continue
                if (!File(path).exists()) continue
                list.add(
                    Video(
                        path, c.getString(1) ?: File(path).name, File(path).parent ?: "",
                        c.getLong(3), c.getLong(4), c.getLong(5), c.getLong(2)
                    )
                )
            }
        } } catch (_: SecurityException) { return emptyList() }
        return list
    }

    private fun sortFolders(f: List<Folder>): List<Folder> {
        val order = prefs.folderOrder.lines().filter { it.isNotEmpty() }
        if (order.isNotEmpty()) return f.sortedWith(
            compareBy(
                { order.indexOf(it.path).let { i -> if (i < 0) Int.MAX_VALUE else i } },
                { it.name.lowercase() }
            )
        )
        val sorted = when (prefs.sort) {
            1 -> f.sortedBy { it.name.lowercase() }
            2 -> f.sortedByDescending { folder -> folder.videos.sumOf { it.size } }
            3 -> f.sortedByDescending { folder -> folder.videos.sumOf { it.duration } }
            else -> f.sortedByDescending { folder -> folder.videos.maxOfOrNull { it.date } ?: 0 }
        }
        return if (prefs.sortAsc) sorted.reversed() else sorted
    }

    private fun showFolders(list: List<Folder>) {
        b.grid.layoutManager = if (prefs.viewList) LinearLayoutManager(this) else GridLayoutManager(this, prefs.columns)
        b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        b.grid.adapter = FolderAdapter(sortFolders(list))
    }

    private fun thumb(video: Video, iv: ImageView) {
        iv.tag = video.path
        iv.outlineProvider = object : android.view.ViewOutlineProvider() {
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
                        android.util.Size(320, 320), null
                    )
                } else {
                    val r = MediaMetadataRetriever()
                    r.setDataSource(video.path)
                    val frame = r.getFrameAtTime(1000000)
                    r.release()
                    frame?.let { Bitmap.createScaledBitmap(it, 320, 180, true) }
                }
            } catch (_: Exception) { null }
            runOnUiThread { if (iv.tag == video.path && bmp != null) iv.setImageBitmap(bmp) }
        }
    }

    inner class FolderAdapter(val items: List<Folder>) : RecyclerView.Adapter<FolderAdapter.H>() {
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
                h.bind.count.text = f.videos.size.toString()
            }
            h.bind.thumb.setImageBitmap(null)
            if (!prefs.hiddenThumbFolders.lines().contains(f.path)) {
                f.videos.firstOrNull()?.let { thumb(it, h.bind.thumb) }
            }
            h.bind.root.setOnClickListener {
                if (f.videos.isEmpty()) {
                    Toast.makeText(this@DoomscrollFolderActivity, "No videos", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(Intent(this@DoomscrollFolderActivity, DoomscrollActivity::class.java).apply {
                        putStringArrayListExtra("paths", ArrayList(f.videos.map { it.path }.shuffled()))
                    })
                }
            }
        }
    }
}

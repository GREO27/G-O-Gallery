package go.ogallery

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.*
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import go.ogallery.databinding.ActivityPlayerBinding
import java.io.File

class PlayerActivity : AppCompatActivity() {
    private lateinit var b: ActivityPlayerBinding
    private lateinit var prefs: Prefs
    private var player: ExoPlayer? = null
    private var paths: List<String> = emptyList()
    private var index = 0
    private var repeatMode = 0
    private val handler = Handler(Looper.getMainLooper())
    private var externalSub: String? = null
    private var subEnabled = true
    private var fontPath: String? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        prefs = Prefs(this)
        paths = intent.getStringArrayListExtra("paths") ?: intent.data?.let { listOf(it.toString()) } ?: emptyList()
        index = intent.getIntExtra("index", 0)
        b.btnBack.setOnClickListener { finish() }
        b.btnPlay.setOnClickListener { toggle() }
        b.btnPrev.setOnClickListener { move(-1) }
        b.btnNext.setOnClickListener { move(1) }
        b.btnSpeed.setOnClickListener { speedPicker() }
        b.btnVolume.setOnClickListener {
            val p = player ?: return@setOnClickListener
            p.volume = if (p.volume > 0f) 0f else 1f
            b.btnVolume.alpha = if (p.volume > 0f) 1f else 0.4f
        }
        b.btnMenu.setOnClickListener { showMenu(it) }
        b.btnInfo.setOnClickListener {
            repeatMode = (repeatMode + 1) % 4
            when (repeatMode) {
                0 -> { player?.shuffleModeEnabled = false; b.btnInfo.setImageResource(R.drawable.ic_repeat); b.btnInfo.alpha = 0.5f; toast("Repeat off") }
                1 -> { b.btnInfo.setImageResource(R.drawable.ic_repeat_one); b.btnInfo.alpha = 1f; toast("Repeat one") }
                2 -> { b.btnInfo.setImageResource(R.drawable.ic_repeat_all); b.btnInfo.alpha = 1f; toast("Repeat all") }
                else -> { player?.shuffleModeEnabled = true; b.btnInfo.setImageResource(R.drawable.ic_shuffle); b.btnInfo.alpha = 1f; toast("Shuffle") }
            }
            applyRepeat()
        }
        b.btnHide.setOnClickListener { showSubtitlePicker() }
        b.btnHide.setOnLongClickListener { showSubtitleSettings(); true }
        b.playerView.setOnClickListener { toggleBars() }
        b.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) player?.seekTo(progress.toLong())
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        start()
        handler.post(progressRunnable)
    }

    private fun currentPath() = paths.getOrNull(index) ?: ""
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun toggleBars() {
        val v = if (b.topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        b.topBar.visibility = v; b.bottomBar.visibility = v
    }

    private fun toggle() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
        b.btnPlay.setImageResource(if (p.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun applyRepeat() {
        player?.repeatMode = when (repeatMode) {
            1 -> Player.REPEAT_MODE_ONE
            2 -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun move(dir: Int) {
        val next = index + dir
        if (next in paths.indices) { index = next; start() }
    }

    private fun subtitleCandidates(path: String): List<File> {
        val video = File(path)
        val dir = video.parentFile ?: return emptyList()
        val base = video.nameWithoutExtension.lowercase()
        val exts = setOf("srt", "vtt", "ass", "ssa", "ttml")
        val all = mutableListOf<File>()
        dir.listFiles()?.filter { exts.contains(it.extension.lowercase()) }?.let { all.addAll(it) }
        try {
            val uri = android.provider.MediaStore.Files.getContentUri("external")
            contentResolver.query(uri, arrayOf(android.provider.MediaStore.Files.FileColumns._ID, android.provider.MediaStore.Files.FileColumns.DATA),
                android.provider.MediaStore.Files.FileColumns.DATA + " LIKE ?",
                arrayOf(dir.absolutePath + "/%"), null)?.use { c ->
                while (c.moveToNext()) {
                    val f = File(c.getString(1) ?: continue)
                    if (exts.contains(f.extension.lowercase()) && all.none { it.name == f.name }) {
                        val copied = File(cacheDir, f.name)
                        try {
                            val itemUri = android.content.ContentUris.withAppendedId(uri, c.getLong(0))
                            contentResolver.openInputStream(itemUri)?.use { input ->
                                copied.outputStream().use { input.copyTo(it) }
                            }
                            if (copied.exists() && copied.length() > 0) all.add(copied) else all.add(f)
                        } catch (_: Exception) { all.add(f) }
                    }
                }
            }
        } catch (_: Exception) {}
        for (sub in listOf("Subtitles", "Subs")) {
            File(dir, sub).listFiles()?.filter { exts.contains(it.extension.lowercase()) }?.let { all.addAll(it) }
        }
        fun score(f: File): Int {
            val name = f.nameWithoutExtension.lowercase()
            return when {
                name == base -> 0
                name.startsWith(base) -> 1
                base.startsWith(name) -> 2
                name.contains(base.take(12)) || base.contains(name.take(12)) -> 3
                else -> 4
            }
        }
        return all.sortedWith(compareBy({ score(it) }, { it.name.lowercase() }))
    }

    private fun sidecar(path: String): File? {
        externalSub?.let { val f = File(it); if (f.exists()) return f }
        return subtitleCandidates(path).firstOrNull()
    }

    private fun start() {
        val path = currentPath()
        if (path.isEmpty()) return
        b.title.text = File(path).name
        player?.release()
        val dataSources = androidx.media3.datasource.DefaultDataSource.Factory(this)
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            this, io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegSubtitleExtractorsFactory()
        ).setDataSourceFactory(dataSources)
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this).apply {
            setParameters(buildUponParameters().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !subEnabled))
        }
        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setRenderersFactory(
                io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory(this)
                    .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            )
            .setMediaSourceFactory(sources)
            .build()
        player = exo
        b.playerView.player = exo
        b.playerView.subtitleView?.visibility = View.GONE
        val builder = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
        sidecar(path)?.let { sub ->
            val mime = when (sub.extension.lowercase()) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                "ttml" -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            builder.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sub))
                    .setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            ))
        }
        exo.setMediaItem(builder.build())
        exo.addListener(object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                val text = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
                b.subtitle.text = text
                b.subtitle.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                applySubStyle()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && repeatMode == 0) move(1)
            }
            override fun onTracksChanged(tracks: Tracks) {
                val hasText = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
                if (hasText) {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
                }
            }
        })
        applyRepeat()
        exo.prepare()
        exo.play()
        b.btnPlay.setImageResource(R.drawable.ic_pause)
    }

    fun applySubStyle() {
        val tv = b.subtitle
        tv.textSize = prefs.subSize.toFloat()
        tv.setTextColor(when (prefs.subColor) {
            1 -> Color.YELLOW; 2 -> Color.CYAN; 3 -> Color.GREEN; else -> Color.WHITE
        })
        tv.typeface = try {
            if (!fontPath.isNullOrEmpty()) Typeface.createFromFile(fontPath)
            else if (prefs.subBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        } catch (_: Exception) { Typeface.DEFAULT }
        if (prefs.subBold && tv.typeface != null) tv.typeface = Typeface.create(tv.typeface, Typeface.BOLD)
        val alpha = prefs.subBgOpacity * 255 / 100
        tv.setBackgroundColor(Color.argb(alpha, 0, 0, 0))
        tv.setPadding(24 + prefs.subBgSize, prefs.subBgSize, 24 + prefs.subBgSize, prefs.subBgSize)
        val parentH = (tv.parent as? View)?.height ?: 0
        val parentW = (tv.parent as? View)?.width ?: 0
        val size = player?.videoSize
        val renderedH = if (size != null && size.width > 0 && size.height > 0 && parentW > 0) {
            val hFromW = (parentW.toFloat() * size.height / size.width).toInt()
            if (hFromW <= parentH) hFromW else parentH
        } else b.playerView.height
        val bottom = ((parentH - renderedH) / 2 + renderedH * prefs.subBottom / 100)
        (tv.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
            it.bottomMargin = bottom.coerceAtLeast(0)
            tv.layoutParams = it
        }
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && p.duration > 0) {
                b.seek.max = p.duration.toInt()
                b.seek.progress = p.currentPosition.toInt()
                b.time.text = fmt(p.currentPosition)
                b.duration.text = fmt(p.duration)
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
        else "%02d:%02d".format(s / 60, s % 60)
    }

    private fun speedPicker() {
        val speeds = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Speed")
            .setItems(speeds.map { "${it}x" }.toTypedArray()) { _, i ->
                player?.setPlaybackSpeed(speeds[i])
                b.btnSpeed.text = "${speeds[i]}x"
            }.show()
    }

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf("Rename", "Copy to", "Move to", "Create shortcut", "Open with", "Set as",
            "Change orientation", "Slideshow", "Subtitle", "Settings").forEach { menu.menu.add(it) }
        menu.setOnMenuItemClickListener {
            when (it.title) {
                "Subtitle" -> showSubtitleSettings()
                "Settings" -> startActivity(Intent(this, SettingsActivity::class.java))
                "Change orientation" -> {
                    requestedOrientation = if (resources.configuration.orientation ==
                        android.content.res.Configuration.ORIENTATION_PORTRAIT)
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                "Open with" -> {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.fromFile(File(currentPath())), "video/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try { startActivity(intent) } catch (_: Exception) { toast("No app found") }
                }
                "Slideshow" -> toast("Slideshow: fade before video ends")
                else -> toast(it.title.toString())
            }
            true
        }
        menu.show()
    }

    private fun showSubtitlePicker() {
        val candidates = subtitleCandidates(currentPath())
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        player?.currentTracks?.groups?.forEach { group ->
            if (group.type == androidx.media3.common.C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val lang = group.getTrackFormat(i).language ?: "und"
                    items.add("Inbuild sub-$lang")
                    actions.add { subEnabled = true; externalSub = null; start() }
                }
            }
        }
        candidates.forEach { cand ->
            items.add(cand.name)
            actions.add { externalSub = cand.absolutePath; subEnabled = true; start() }
        }
        items.add("Off")
        actions.add { subEnabled = false; b.subtitle.visibility = android.view.View.GONE }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Subtitle")
            .setItems(items.toTypedArray()) { _, i -> actions[i]() }
            .show()
    }

    private fun showSubtitleSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 32, 48, 16)
        }
        fun slider(label: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
            val tv = TextView(this).apply { text = "$label: $value" }
            layout.addView(tv)
            layout.addView(SeekBar(this).apply {
                this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) {
                        val v = p + min; tv.text = "$label: $v"; onChange(v); applySubStyle()
                        if (b.subtitle.text.isNullOrEmpty()) { b.subtitle.text = "Subtitle preview"; b.subtitle.visibility = View.VISIBLE }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
        }
        slider("Size (sp)", 10, 40, prefs.subSize) { prefs.subSize = it }
        slider("Bottom distance (%)", 0, 40, prefs.subBottom) { prefs.subBottom = it }
        slider("Sync offset (ms)", -5000, 5000, prefs.subSync) { prefs.subSync = it }
        slider("Background size", 0, 40, prefs.subBgSize) { prefs.subBgSize = it }
        slider("Background opacity (%)", 0, 100, prefs.subBgOpacity) { prefs.subBgOpacity = it }
        layout.addView(CheckBox(this).apply {
            text = "Bold"; isChecked = prefs.subBold
            setOnCheckedChangeListener { _, c -> prefs.subBold = c; applySubStyle() }
        })
        val candidates = subtitleCandidates(currentPath())
        if (candidates.isNotEmpty()) {
            layout.addView(TextView(this).apply { text = "Subtitle in folder"; setPadding(0, 24, 0, 0) })
            val used = externalSub?.let { java.io.File(it).name }
                ?: SubtitleSupport.findSidecar(currentPath())?.name
                ?: candidates.firstOrNull()?.name ?: "None"
            layout.addView(TextView(this).apply { text = "Used: $used"; alpha = 0.7f; textSize = 13f; setPadding(0, 8, 0, 8) })
            candidates.forEach { cand ->
                layout.addView(Button(this).apply {
                    text = cand.name; isAllCaps = false; maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setOnClickListener { externalSub = cand.absolutePath; toast(cand.name); start() }
                })
            }
            layout.addView(Button(this).apply {
                text = "Clear external subtitle"; isAllCaps = false
                setOnClickListener { externalSub = null; toast("External subtitle cleared"); start() }
            })
        }
        layout.addView(Button(this).apply {
            text = "Choose external subtitle"; isAllCaps = false
            setOnClickListener { pickFile(4101) }
        })
        layout.addView(Button(this).apply {
            text = "Choose custom font"; isAllCaps = false
            setOnClickListener { pickFile(4102) }
        })
        layout.addView(TextView(this).apply {
            text = "Video: " + currentPath(); textSize = 12f; setPadding(0, 24, 0, 0)
        })
        val colors = arrayOf("White", "Yellow", "Cyan", "Green")
        layout.addView(TextView(this).apply { text = "Color"; setPadding(0, 24, 0, 0) })
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, colors)
        spinner.setSelection(prefs.subColor)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.subColor = pos; applySubStyle()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        layout.addView(spinner)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Subtitle")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(R.drawable.subtitle_dialog_bg)
    }

    private fun pickFile(code: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
        }
        @Suppress("DEPRECATION") startActivityForResult(intent, code)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            var name = "picked.srt"
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
            val dir = File(cacheDir, "subtitle"); dir.mkdirs()
            val out = File(dir, name)
            contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            if (requestCode == 4101) { externalSub = out.absolutePath; toast("Subtitle: $name"); start() }
            else if (requestCode == 4102) { fontPath = out.absolutePath; applySubStyle() }
        } catch (e: Exception) { toast("Failed: ${e.message}") }
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressRunnable)
        player?.release()
        super.onDestroy()
    }
}

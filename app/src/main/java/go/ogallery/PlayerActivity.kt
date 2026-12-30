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
    private var repeatMode = -1
    private val handler = Handler(Looper.getMainLooper())
    private var externalSub: String? = null
    private var lastCues: List<androidx.media3.common.text.Cue> = emptyList()
    private var subEnabled = true
    private var lastTap = 0L
    private var lastTapX = 0f
    private var fontPath: String? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = Prefs(this)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (prefs.immersive) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        setContentView(b.root)
applyBars(resources.configuration)
        if (prefs.hideFade) { b.topBar.background = null; b.bottomBar.background = null }
        paths = intent.getStringArrayListExtra("paths") ?: intent.data?.let { listOf(it.toString()) } ?: emptyList()
        index = intent.getIntExtra("index", 0)
        b.btnBack.setOnClickListener { finish() }
        b.playerView.setOnTouchListener { v, e ->
            if (e.action == android.view.MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) {
                    val sec = prefs.tapSeconds * 1000L
                    if (e.x < v.width / 2) { player?.seekTo(((player?.currentPosition ?: 0) - sec).coerceAtLeast(0)); topToast("-" + prefs.tapSeconds) }
                    else { player?.seekTo((player?.currentPosition ?: 0) + sec); topToast("+" + prefs.tapSeconds) }
                    lastTap = 0
                } else lastTap = now
            }
            false
        }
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
            if (repeatMode < 0) repeatMode = prefs.repeatDefault
        applyRepeat()
        }
        b.btnAspect.setOnClickListener {
            val modes = arrayOf("Fit", "Fill", "Zoom")
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Aspect ratio")
                .setItems(modes) { _, i ->
                    b.playerView.resizeMode = when (i) {
                        1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    toast(modes[i])
                }.show()
        }
        b.btnAspect.setOnLongClickListener {
            requestedOrientation = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT)
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            true
        }
        b.btnHide.setOnClickListener { showSubtitleMenu() }
        b.btnHide.setOnLongClickListener { showSubtitleMenu(); true }
        b.playerView.setOnClickListener { toggleBars() }
        b.seek.setLabelFormatter { value -> fmt(value.toLong()) }
        b.seek.addOnChangeListener { _, value, fromUser ->
            if (fromUser) player?.seekTo(value.toLong())
        }
        start()
        handler.post(progressRunnable)
    }

    private fun applyBars(c: android.content.res.Configuration) {
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        if (c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            b.topBar.setPadding(dp(8), dp(6), dp(8), 0)
            b.bottomBar.setPadding(dp(4), 0, dp(4), dp(4))
        } else {
            b.topBar.setPadding(dp(8), dp(50), dp(8), 0)
            b.bottomBar.setPadding(dp(16), 0, dp(16), dp(16))
        }
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyBars(newConfig)
    }
    private fun currentPath() = paths.getOrNull(index) ?: ""
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun topToast(t: String) {
        val tv = android.widget.TextView(this).apply {
            text = t; setTextColor(android.graphics.Color.WHITE); textSize = 16f
            setPadding(32, 16, 32, 16); setBackgroundResource(R.drawable.time_pill)
        }
        Toast(this).apply {
            duration = Toast.LENGTH_SHORT; view = tv
            setGravity(android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL, 0, 48)
            show()
        }
    }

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
            .setRenderersFactory(SubtitleSupport.renderersFactory(this, "hw+") { 0 })
            .setMediaSourceFactory(sources)
            .build()
        player = exo
        b.playerView.player = exo
        b.playerView.subtitleView?.visibility = View.VISIBLE
        val builder = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
        externalSub?.let { java.io.File(it) }?.takeIf { it.exists() }?.let { sub ->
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
                val sv = b.playerView.subtitleView ?: return
                if (!subEnabled) { sv.setCues(emptyList()); return }
                lastCues = cueGroup.cues
                sv.setCues(cueGroup.cues.map { cue ->
                    cue.buildUpon()
                        .setTextAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                        .setPosition(0.5f)
                        .setPositionAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE)
                        .setSize((0.5f + prefs.subBgSize / 80f).coerceAtMost(1f))
                        .setLine(1f - prefs.subBottom / 100f, androidx.media3.common.text.Cue.LINE_TYPE_FRACTION)
                        .setLineAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_END)
                        .build()
                })
                applySubStyle()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && repeatMode == 3) { index = paths.indices.random(); start() }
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
        val sv0 = b.playerView.subtitleView
        if (sv0 != null && lastCues.isNotEmpty() && subEnabled) {
            sv0.setCues(lastCues.map { cue ->
                cue.buildUpon()
                    .setTextAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                    .setPosition(0.5f)
                    .setPositionAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE)
                    .setSize((0.5f + prefs.subBgSize / 80f).coerceAtMost(1f))
                    .setLine(1f - prefs.subBottom / 100f, androidx.media3.common.text.Cue.LINE_TYPE_FRACTION)
                    .setLineAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_END)
                    .build()
            })
        }
        val sv = b.playerView.subtitleView ?: return
        sv.setApplyEmbeddedStyles(false)
        sv.setApplyEmbeddedFontSizes(false)
        sv.setFractionalTextSize(prefs.subSize / 300f)
        sv.setBottomPaddingFraction(prefs.subBottom / 100f)
        val color = when (prefs.subColor) {
            1 -> Color.YELLOW; 2 -> Color.CYAN; 3 -> Color.GREEN; else -> Color.WHITE
        }
        val alpha = prefs.subBgOpacity * 255 / 100
        sv.setStyle(
            androidx.media3.ui.CaptionStyleCompat(
                color, Color.argb(alpha, 0, 0, 0), Color.TRANSPARENT,
                if (prefs.subOutlineSize > 0) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.BLACK,
                if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 400 + prefs.subBoldSize * 100, false) else if (prefs.subBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            )
        )
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && p.duration > 0) {
                b.seek.valueTo = p.duration.coerceAtLeast(1).toFloat()
                if (!b.seek.isPressed) b.seek.value = p.currentPosition.toFloat().coerceIn(0f, b.seek.valueTo)
                b.time.text = fmt(p.currentPosition)
                b.duration.text = fmt(p.duration)
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onPause() {
        super.onPause()
        if (!prefs.backgroundPlay) player?.pause()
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
        listOf("Rename", "Copy to", "Move to", "Create shortcut", "Open with", "Aspect ratio",
            "Change orientation", "Slideshow", "Settings").forEach { menu.menu.add(it) }
        menu.setOnMenuItemClickListener {
            when (it.title) {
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
                "Aspect ratio" -> {
                    val modes = arrayOf("Fit", "Fill", "Zoom")
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Aspect ratio")
                        .setItems(modes) { _, i ->
                            b.playerView.resizeMode = when (i) {
                                1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                                2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            toast(modes[i])
                        }.show()
                }
                "Slideshow" -> toast("Slideshow: fade before video ends")
                else -> toast(it.title.toString())
            }
            true
        }
        menu.show()
    }

    private fun showSubtitleMenu() {
        val items = arrayOf("Pilih trek subtitle", "File subtitle", "Atur subtitle")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Subtitle")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showTrackPicker()
                    1 -> pickFile(4101)
                    else -> showSubtitleCustomize()
                }
            }.show()
    }

    private fun showTrackPicker() {
        val exo = player ?: return
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val labels = mutableListOf("Mati")
        val actions = mutableListOf<() -> Unit>({
            subEnabled = false
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        })
        groups.forEach { group ->
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                labels.add((format.label ?: format.language ?: "Trek") + if (group.isTrackSelected(i)) "  (aktif)" else "")
                actions.add {
                    subEnabled = true
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i))
                        .build()
                }
            }
        }
        externalSub?.let { labels.add(java.io.File(it).name); actions.add { subEnabled = true; start() } }
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Subtitle")
            .setItems(labels.toTypedArray()) { _, i -> actions[i]() }.show()
    }

    private fun showSubtitleCustomize() {
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }
        fun slider(label: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
            val tv = android.widget.TextView(this).apply { text = "$label: $value" }
            val sb = android.widget.SeekBar(this).apply {
                this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, f: Boolean) {
                        val v = p + min; tv.text = "$label: $v"; onChange(v); applySubStyle()
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            }
            layout.addView(tv); layout.addView(sb)
        }
        slider("Size", 10, 40, prefs.subSize) { prefs.subSize = it }
        slider("Bottom distance (%)", 0, 40, prefs.subBottom) { prefs.subBottom = it }
        slider("Bold size", 0, 3, prefs.subBoldSize) { prefs.subBoldSize = it }
        slider("Outline size", 0, 10, prefs.subOutlineSize) { prefs.subOutlineSize = it }
        slider("Background opacity (%)", 0, 100, prefs.subBgOpacity) { prefs.subBgOpacity = it }
        layout.addView(android.widget.CheckBox(this).apply {
            text = "Bold"; isChecked = prefs.subBold
            setOnCheckedChangeListener { _, c -> prefs.subBold = c; applySubStyle() }
        })
        layout.addView(android.widget.CheckBox(this).apply {
            text = "Outline"; isChecked = prefs.subOutline
            setOnCheckedChangeListener { _, c -> prefs.subOutline = c; applySubStyle() }
        })
        val colors = arrayOf("White", "Yellow", "Cyan", "Green")
        layout.addView(android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@PlayerActivity, android.R.layout.simple_spinner_dropdown_item, colors)
            setSelection(prefs.subColor)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(a: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                    prefs.subColor = pos; applySubStyle()
                }
                override fun onNothingSelected(a: android.widget.AdapterView<*>?) {}
            }
        })
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Atur subtitle")
            .setView(android.widget.ScrollView(this).apply { addView(layout) })
            .setPositiveButton("OK", null).show()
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

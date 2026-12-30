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
    private var subOn = true
    private var manualSub: String? = null
    private var player: ExoPlayer? = null
    private var paths: List<String> = emptyList()
    private var index = 0
    private var repeatMode = -1
    private val handler = Handler(Looper.getMainLooper())
    private var lastTap = 0L
    private var lastTapX = 0f

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = Prefs(this)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (prefs.immersive) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        setContentView(b.root)
        if (prefs.hideFade) { b.topBar.background = null; b.bottomBar.background = null }
        paths = intent.getStringArrayListExtra("paths") ?: intent.data?.let { listOf(it.toString()) } ?: emptyList()
        index = intent.getIntExtra("index", 0)
        b.btnBack.setOnClickListener { finish() }
        b.playerView.setOnTouchListener { v, e ->
            if (e.action == android.view.MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) {
                    val sec = prefs.tapSeconds * 1000L
                    if (e.x < v.width / 2) player?.seekTo(((player?.currentPosition ?: 0) - sec).coerceAtLeast(0))
                    else player?.seekTo((player?.currentPosition ?: 0) + sec)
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
        exo.addListener(object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                val sv = b.playerView.subtitleView ?: return
                if (!subOn) { sv.setCues(emptyList()); return }
                sv.setCues(cueGroup.cues.map { cue ->
                    cue.buildUpon()
                        .setTextAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                        .setPosition(0.5f)
                        .setPositionAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE)
                        .setSize((0.5f + prefs.subBgSize / 80f).coerceAtMost(1f))
                        .build()
                })
                applySubStyle()
            }
        })
        applyRepeat()
        }
        b.btnHide.setOnClickListener {
            subOn = !subOn
            b.playerView.subtitleView?.visibility = if (subOn) View.VISIBLE else View.GONE
            toast(if (subOn) "Subtitle on" else "Subtitle off")
        }
        b.btnHide.setOnLongClickListener { showSubCustomize(); true }
        b.playerView.setOnClickListener { toggleBars() }
        b.seek.setLabelFormatter { value -> fmt(value.toLong()) }
        b.seek.addOnChangeListener { _, value, fromUser ->
            if (fromUser) player?.seekTo(value.toLong())
        }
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

    private fun toggleControls() {
        val v = if (b.topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        b.topBar.visibility = v; b.bottomBar.visibility = v
    }

    private fun start() {
        val path = currentPath()
        if (path.isEmpty()) return
        b.title.text = File(path).name
        player?.release()
        val dataSources = androidx.media3.datasource.DefaultDataSource.Factory(this)
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSources)
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this).apply {
            setParameters(buildUponParameters().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false))
        }
        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(sources)
            .build()
        player = exo
        b.playerView.player = exo
        b.playerView.subtitleView?.visibility = View.VISIBLE
        val builder = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
        val subFile = manualSub?.let { File(it) }?.takeIf { it.exists() }
            ?: File(path).parentFile?.listFiles()?.firstOrNull { f ->
                f.extension.lowercase() in listOf("vtt","srt","ass","ssa","ttml") &&
                f.nameWithoutExtension.startsWith(File(path).nameWithoutExtension)
            }
        subFile?.let { sub ->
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
        exo.addListener(object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                val sv = b.playerView.subtitleView ?: return
                if (!subOn) { sv.setCues(emptyList()); return }
                sv.setCues(cueGroup.cues.map { cue ->
                    cue.buildUpon()
                        .setTextAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                        .setPosition(0.5f)
                        .setPositionAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_MIDDLE)
                        .setSize((0.5f + prefs.subBgSize / 80f).coerceAtMost(1f))
                        .build()
                })
                applySubStyle()
            }
        })
        applyRepeat()
        exo.prepare()
        exo.play()
        b.btnPlay.setImageResource(R.drawable.ic_pause)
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
        listOf("Rename", "Copy to", "Move to", "Create shortcut", "Open with", "Set as",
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
                "Slideshow" -> toast("Slideshow: fade before video ends")
                else -> toast(it.title.toString())
            }
            true
        }
        menu.show()
    }


    private fun pickSubtitle() {
        val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "*/*"
        }
        startActivityForResult(intent, 4101)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 4101 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        } ?: "subtitle.srt"
        val out = File(cacheDir, name)
        contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
        manualSub = out.absolutePath
        toast("Subtitle: $name")
        start()
    }

    private fun showSubCustomize() {
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 24, 48, 24)
        }
        fun slider(label: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
            val tv = android.widget.TextView(this).apply { text = "$label: $value" }
            val sb = android.widget.SeekBar(this).apply {
                this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                        val v = p + min; tv.text = "$label: $v"; onChange(v); applySubStyle()
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            }
            layout.addView(tv); layout.addView(sb)
        }
        slider("Font size", 10, 32, prefs.subSize) { prefs.subSize = it }
        slider("Bold size", 0, 3, prefs.subBoldSize) { prefs.subBoldSize = it }
        slider("Height", 0, 40, prefs.subBottom) { prefs.subBottom = it }
        slider("Background size", 0, 40, prefs.subBgSize) { prefs.subBgSize = it }
        slider("Background opacity", 0, 100, prefs.subBgOpacity) { prefs.subBgOpacity = it }
        val pick = android.widget.Button(this).apply {
            text = "Choose external subtitle"; setOnClickListener { pickSubtitle() }
        }
        layout.addView(pick)
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Subtitle")
            .setView(android.widget.ScrollView(this).apply { addView(layout) })
            .setPositiveButton("OK", null).show()
    }

    private fun applySubStyle() {
        val sv = b.playerView.subtitleView ?: return
        sv.setApplyEmbeddedStyles(false)
        sv.setApplyEmbeddedFontSizes(false)
        sv.setFractionalTextSize(prefs.subSize / 300f)
        sv.setBottomPaddingFraction(prefs.subBottom / 100f)
        val alpha = prefs.subBgOpacity * 255 / 100
        sv.setStyle(androidx.media3.ui.CaptionStyleCompat(
            Color.WHITE, Color.argb(alpha, 0, 0, 0), Color.TRANSPARENT,
            androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK,
            if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 400 + prefs.subBoldSize * 100, false) else Typeface.DEFAULT_BOLD
        ))
    }
}

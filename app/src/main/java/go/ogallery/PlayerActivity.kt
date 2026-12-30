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
    private var subEnabled = false
    private var lastTap = 0L
    private var lastTapX = 0f
    private var fontPath: String? = null
    private var decoderMode: String? = null
    private var nativeSubStyle = false

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = Prefs(this)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()
        setContentView(b.root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(b.bottomBar) { v, insets ->
            val portrait = resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            var bottom = insets.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.navigationBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout()).bottom
            if (portrait && android.os.Build.VERSION.SDK_INT < 30 && bottom == 0) {
                val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
                if (id > 0) bottom = resources.getDimensionPixelSize(id)
            }
            val base = if (portrait) (16 * resources.displayMetrics.density).toInt() else (4 * resources.displayMetrics.density).toInt()
            v.setPadding(v.paddingLeft, 0, v.paddingRight, base + if (portrait) bottom else 0)
            insets
        }
        applyBars(resources.configuration)
        androidx.core.view.ViewCompat.requestApplyInsets(b.root)
        if (prefs.hideFade) { b.scrimTopView.visibility = View.GONE; b.bottomBar.background = null }
        paths = intent.getStringArrayListExtra("paths") ?: intent.data?.let { listOf(it.toString()) } ?: emptyList()
        index = intent.getIntExtra("index", 0)
        b.btnBack.setOnClickListener { finish() }
        b.playerView.setOnTouchListener { v, e ->
            if (prefs.holdSpeed && e.action == android.view.MotionEvent.ACTION_DOWN && (e.x < v.width * 0.25f || e.x > v.width * 0.75f)) {
                handler.postDelayed({ player?.setPlaybackSpeed(2f); b.seekToast.text = "2x"; b.seekToast.visibility = View.VISIBLE }, 400)
            }
            if (e.action == android.view.MotionEvent.ACTION_UP || e.action == android.view.MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacksAndMessages(null); handler.post(progressRunnable)
                if (player?.playbackParameters?.speed == 2f) { player?.setPlaybackSpeed(1f); b.seekToast.visibility = View.GONE }
            }
            if (e.action == android.view.MotionEvent.ACTION_UP && prefs.tapSide && e.eventTime - e.downTime < 300) {
                if (e.x < v.width * 0.05f) { move(-1); return@setOnTouchListener true }
                if (e.x > v.width * 0.95f) { move(1); return@setOnTouchListener true }
            }
            if (e.action == android.view.MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) {
                    val sec = prefs.tapSeconds * 1000L
                    if (e.x >= v.width * 0.05f && e.x < v.width * 0.20f) { player?.seekTo(((player?.currentPosition ?: 0) - sec).coerceAtLeast(0)); topToast("-" + prefs.tapSeconds) }
                    else if (e.x > v.width * 0.80f && e.x <= v.width * 0.95f) { player?.seekTo((player?.currentPosition ?: 0) + sec); topToast("+" + prefs.tapSeconds) }
                    lastTap = 0
                } else lastTap = now
            }
            false
        }
        b.btnPlay.setOnClickListener { toggle() }
        b.btnPrev.setOnClickListener { move(-1) }
        b.btnNext.setOnClickListener { move(1) }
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
        b.btnHide.alpha = 0.5f
        b.btnHide.setOnClickListener {
            subEnabled = !subEnabled
            b.btnHide.alpha = if (subEnabled) 1f else 0.5f
            player?.let { exo ->
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subEnabled).build()
            }
            b.playerView.subtitleView?.visibility = if (nativeSubStyle && subEnabled) View.VISIBLE else View.GONE
            if (!subEnabled) { b.subCustom.text = ""; b.subLoading.visibility = View.GONE }
            toast(if (subEnabled) "Subtitle on" else "Subtitle off")
        }
        b.btnHide.setOnLongClickListener { showSubtitleMenu(); true }
        b.playerView.setOnClickListener { toggleBars() }
        b.seek.setLabelFormatter { value -> fmt(value.toLong()) }
        b.seek.addOnChangeListener { _, value, fromUser ->
            if (fromUser) player?.seekTo(value.toLong())
        }
        start()
        handler.post(progressRunnable)
    }

    private fun applyImmersive() {
        if (!prefs.immersive) return
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
            or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    override fun onResume() { super.onResume(); applyImmersive() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) applyImmersive() }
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
        androidx.core.view.ViewCompat.requestApplyInsets(b.root)
    }
    private fun currentPath() = paths.getOrNull(index) ?: ""
    private fun toast(t: String) {
        b.seekToast.text = t
        b.seekToast.animate().cancel()
        b.seekToast.alpha = 0f; b.seekToast.visibility = View.VISIBLE
        b.seekToast.animate().alpha(1f).setDuration(50).start()
        b.seekToast.removeCallbacks(null)
        b.seekToast.postDelayed({
            b.seekToast.animate().alpha(0f).setDuration(50).withEndAction { b.seekToast.visibility = View.GONE }.start()
        }, 400)
    }
    private fun topToast(t: String) = toast(t)

    private fun toggleBars() {
        val v = if (b.topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        b.topBar.visibility = v; b.bottomBar.visibility = v; b.scrimTopView.visibility = if (prefs.hideFade) View.GONE else v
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

    private fun start(resumePosition: Long = 0L, resumePlay: Boolean = true, resumeSpeed: Float = 1f) {
        val path = currentPath()
        if (path.isEmpty()) return
        b.title.text = File(path).name
        player?.release()
        val dataSources = androidx.media3.datasource.DefaultDataSource.Factory(this)
        val is3gp = File(path).extension.lowercase() in listOf("3gp", "3gpp")
        val effectiveDecoder = if (is3gp) "sw" else (decoderMode ?: prefs.defaultDecoder)
        val hasAss = externalSub?.let { File(it).extension.lowercase() in listOf("ass", "ssa") } == true
        nativeSubStyle = hasAss || externalSub?.let { File(it).extension.lowercase() in listOf("ttml", "xml") } == true
        val useNativeSub = nativeSubStyle || is3gp
        b.subLoading.visibility = if (subEnabled && hasAss) View.VISIBLE else View.GONE
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this).apply {
            setParameters(buildUponParameters().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !subEnabled))
        }
        val exo = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setRenderersFactory(SubtitleSupport.renderersFactory(this, effectiveDecoder) { 0 })
            .build()
        player = exo
        b.playerView.player = exo
        b.subCustom.setBackgroundColor(Color.TRANSPARENT); b.subCustom.isClickable = false; b.subCustom.isFocusable = false
        try { b.playerView.subtitleView?.apply {
            setBackgroundColor(Color.TRANSPARENT); isClickable = false; isFocusable = false
            setApplyEmbeddedStyles(nativeSubStyle)
            setApplyEmbeddedFontSizes(nativeSubStyle)
            visibility = if (nativeSubStyle && subEnabled) View.VISIBLE else View.GONE
        } } catch (_: Exception) {}
        b.subCustom.visibility = if (nativeSubStyle) View.GONE else View.VISIBLE
        val builder = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
        externalSub?.let { java.io.File(it) }?.takeIf { it.exists() }?.let { sub ->
            val mime = SubtitleSupport.mimeFor(sub.extension)
            builder.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sub))
                    .setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            ))
        }
        if (useNativeSub) {
            val mode = if (nativeSubStyle) io.github.anilbeesetti.nextlib.media3ext.ffdecoder.SubtitleRenderingMode.FFMPEG else io.github.anilbeesetti.nextlib.media3ext.ffdecoder.SubtitleRenderingMode.MEDIA3
            exo.setMediaSource(io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegMediaSourceFactory(dataSources).createMediaSource(builder.build(), mode))
        } else {
            exo.setMediaItem(builder.build())
        }
        if (effectiveDecoder == "sw") {
            try {
                android.util.Log.i("GO-Decoder", "sw available=" + io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary.isAvailable() + " path=" + path)
            } catch (e: Exception) { android.util.Log.e("GO-Decoder", "FfmpegLibrary check failed", e) }
        }
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("GO-Decoder", "PlaybackException decoder=" + effectiveDecoder + " path=" + path, error)
                b.subLoading.visibility = View.GONE
            }
            override fun onCues(cueGroup: CueGroup) {
                b.subLoading.visibility = View.GONE
                lastCues = cueGroup.cues
                b.subCustom.text = if (subEnabled) cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n") else ""
                applySubStyle()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && repeatMode == 3) { index = paths.indices.random(); start() }
            }
            override fun onTracksChanged(tracks: Tracks) {
                val activeAss = tracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { i ->
                        group.isTrackSelected(i) && group.getTrackFormat(i).sampleMimeType in listOf(MimeTypes.TEXT_SSA, "text/x-ssa")
                    }
                }
                if (!activeAss) b.subLoading.visibility = View.GONE
                val isDisabled = exo.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                if (isDisabled != !subEnabled) {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subEnabled).build()
                }
            }
        })
        applyRepeat()
        exo.prepare()
        if (resumePosition > 0) exo.seekTo(resumePosition)
        exo.setPlaybackSpeed(resumeSpeed)
        exo.playWhenReady = resumePlay
        if (resumePlay) exo.play()
        b.btnPlay.setImageResource(R.drawable.ic_pause)
    }

    fun applySubStyle() {
        b.subCustom.apply {
            textSizeSp = prefs.subSize.toFloat()
            color = when (prefs.subColor) { 1 -> Color.YELLOW; 2 -> Color.CYAN; 3 -> Color.GREEN; else -> Color.WHITE }
            outlineSize = if (prefs.subOutline) prefs.subOutlineSize else 0
            bgSize = prefs.subBgSize; bgOpacity = prefs.subBgOpacity
            bold = prefs.subBold; bottomPercent = prefs.subBottom; fontFile = fontPath
            if (!subEnabled) text = ""
            invalidate()
        }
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
        val currentSpeed = player?.playbackParameters?.speed ?: 1f
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Speed")
            .setSingleChoiceItems(speeds.map { "${it}x" }.toTypedArray(), speeds.indexOfFirst { it == currentSpeed }) { d, i -> d.dismiss()
                player?.setPlaybackSpeed(speeds[i])
                toast("${speeds[i]}x")
            }.show()
    }

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf("Rename", "Speed", "Aspect ratio", "Change orientation", "Slideshow", "Decoder (" + when (decoderMode ?: prefs.defaultDecoder) { "hw" -> "HW"; "sw" -> "SW"; else -> "HW+" } + ")").forEach { menu.menu.add(it) }
        menu.setOnMenuItemClickListener {
            when (it.title) {
                "Rename" -> {
                    val input = com.google.android.material.textfield.TextInputEditText(this).apply { setText(File(currentPath()).nameWithoutExtension) }
                    val inputLayout = com.google.android.material.textfield.TextInputLayout(this, null, com.google.android.material.R.attr.textInputStyle).apply {
                        boxBackgroundMode = com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE
                        setBoxCornerRadii(36f, 36f, 36f, 36f)
                        hint = "Name"
                        addView(input)
                    }
                    val renameContainer = android.widget.FrameLayout(this).apply {
                        val pad = (20 * resources.displayMetrics.density).toInt()
                        setPadding(pad, pad / 2, pad, 0)
                        addView(inputLayout)
                    }
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Rename").setView(renameContainer)
                        .setPositiveButton("OK") { _, _ ->
                            val f = File(currentPath()); val dest = File(f.parent, input.text.toString() + "." + f.extension)
                            if (f.renameTo(dest)) { paths = paths.toMutableList().also { it[index] = dest.absolutePath }; b.title.text = dest.name; toast("Renamed") } else toast("Rename failed")
                        }.setNegativeButton("Cancel", null).show()
                }
                "Speed" -> speedPicker()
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
                    val checkedAspect = when (b.playerView.resizeMode) {
                        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL -> 1
                        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> 2
                        else -> 0
                    }
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Aspect ratio")
                        .setSingleChoiceItems(modes, checkedAspect) { d, i -> d.dismiss()
                            b.playerView.resizeMode = when (i) {
                                1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                                2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            toast(modes[i])
                        }.show()
                }
                "Slideshow" -> showSlideshowSettings()
                else -> if (it.title.toString().startsWith("Decoder")) {
                    val labels = arrayOf("HW (Hardware)", "HW+ (Auto / Fallback)", "SW (Software / FFmpeg)")
                    val values = arrayOf("hw", "hw_plus", "sw")
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Decoder")
                        .setSingleChoiceItems(labels, values.indexOf(decoderMode ?: prefs.defaultDecoder).coerceAtLeast(0)) { d, i ->
                            d.dismiss()
                            val pos = player?.currentPosition ?: 0L
                            val play = player?.playWhenReady ?: true
                            val speed = player?.playbackParameters?.speed ?: 1f
                            decoderMode = values[i]
                            start(pos, play, speed)
                            toast("Decoder: " + labels[i])
                        }.show()
                }
            }
            true
        }
        menu.show()
    }

    private fun showSubtitleMenu() {
        val items = arrayOf("Pilih trek subtitle", "File subtitle", "Atur subtitle")
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 16, 48, 16)
        }
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        items.forEachIndexed { which, label ->
            if (which > 0) layout.addView(android.view.View(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, 1)
                setBackgroundColor(android.graphics.Color.argb(40, 128, 128, 128))
            })
            layout.addView(android.widget.TextView(this).apply {
                text = label; textSize = 16f
                minimumHeight = (52 * resources.displayMetrics.density).toInt()
                gravity = android.view.Gravity.CENTER_VERTICAL
                setOnClickListener {
                    dialog.dismiss()
                    when (which) {
                        0 -> showTrackPicker()
                        1 -> pickFile(4101)
                        else -> showSubtitleCustomize()
                    }
                }
            })
        }
        dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Subtitle").setView(layout).show()
    }

    private var slideshowRunnable: Runnable? = null
    private fun showSlideshowSettings() {
        val anims = arrayOf("Fade", "Slide", "None")
        val intervals = arrayOf("Video length", "5 seconds", "10 seconds", "30 seconds", "60 seconds")
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 16)
        }
        fun row(label: String, value: () -> String, click: (android.widget.TextView) -> Unit) {
            val tv = android.widget.TextView(this).apply {
                text = label + "\n" + value(); textSize = 16f
                minimumHeight = (56 * resources.displayMetrics.density).toInt()
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            tv.setOnClickListener { click(tv) }
            layout.addView(tv)
        }
        row("Animation", { anims[prefs.slideshowAnim] }) { tv ->
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Animation")
                .setSingleChoiceItems(anims, prefs.slideshowAnim) { d, i ->
                    prefs.slideshowAnim = i; tv.text = "Animation\n" + anims[i]; d.dismiss()
                }.show()
        }
        row("Interval", { intervals[prefs.slideshowInterval] }) { tv ->
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Interval")
                .setSingleChoiceItems(intervals, prefs.slideshowInterval) { d, i ->
                    prefs.slideshowInterval = i; tv.text = "Interval\n" + intervals[i]; d.dismiss()
                }.show()
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Slideshow")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Mulai") { _, _ -> startSlideshow() }
            .show()
    }

    private fun startSlideshow() {
        slideshowRunnable?.let { handler.removeCallbacks(it) }
        val seconds = listOf(0, 5, 10, 30, 60)[prefs.slideshowInterval]
        val delay = if (seconds > 0) seconds * 1000L
            else ((player?.duration ?: 0) - (player?.currentPosition ?: 0)).coerceAtLeast(1000L)
        val runnable = Runnable {
            when (prefs.slideshowAnim) {
                0 -> b.playerView.animate().alpha(0f).setDuration(300).withEndAction {
                    move(1); b.playerView.animate().alpha(1f).setDuration(300).start(); startSlideshow()
                }.start()
                1 -> b.playerView.animate().translationX(-b.playerView.width.toFloat()).setDuration(300).withEndAction {
                    move(1); b.playerView.translationX = b.playerView.width.toFloat()
                    b.playerView.animate().translationX(0f).setDuration(300).start(); startSlideshow()
                }.start()
                else -> { move(1); startSlideshow() }
            }
        }
        slideshowRunnable = runnable
        handler.postDelayed(runnable, delay)
        toast("Slideshow")
    }

    private fun showTrackPicker() {
        val exo = player ?: return
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val labels = mutableListOf("Mati")
        var checkedTrack = if (subEnabled) -1 else 0
        val actions = mutableListOf<() -> Unit>({
            subEnabled = false
            b.playerView.subtitleView?.visibility = View.GONE
            b.subCustom.visibility = View.GONE
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        })
        groups.forEach { group ->
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                if (group.isTrackSelected(i) && subEnabled) checkedTrack = labels.size
                val fmt = when (format.sampleMimeType) {
                    MimeTypes.TEXT_SSA -> "SSA/ASS"
                    MimeTypes.TEXT_VTT -> "VTT"
                    MimeTypes.APPLICATION_SUBRIP -> "SRT"
                    MimeTypes.APPLICATION_TTML -> "TTML"
                    MimeTypes.APPLICATION_PGS -> "PGS"
                    MimeTypes.APPLICATION_DVBSUBS -> "DVB"
                    else -> format.sampleMimeType?.substringAfterLast('/')?.uppercase() ?: "SUB"
                }
                labels.add(listOfNotNull(format.label, format.language, fmt).joinToString(" · "))
                actions.add {
                    subEnabled = true
                    nativeSubStyle = format.sampleMimeType in listOf(MimeTypes.TEXT_SSA, MimeTypes.APPLICATION_TTML, "text/x-ssa", "application/ttml+xml")
                    b.playerView.subtitleView?.setApplyEmbeddedStyles(nativeSubStyle)
                    b.playerView.subtitleView?.setApplyEmbeddedFontSizes(nativeSubStyle)
                    b.playerView.subtitleView?.visibility = if (nativeSubStyle && subEnabled) View.VISIBLE else View.GONE
                    b.subCustom.visibility = if (!nativeSubStyle && subEnabled) View.VISIBLE else View.GONE
                    applySubStyle()
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i))
                        .build()
                }
            }
        }
        externalSub?.let { labels.add(java.io.File(it).name); actions.add { subEnabled = true; start(exo.currentPosition, exo.playWhenReady, exo.playbackParameters.speed) } }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Pilih trek subtitle")
            .setSingleChoiceItems(labels.toTypedArray(), checkedTrack) { d, i -> actions[i](); d.dismiss() }.show()
    }

    private fun showSubtitleCustomize() {
        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }
        fun slider(label: String, min: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
            val header = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
            val tv = android.widget.TextView(this).apply { text = value.toString(); gravity = android.view.Gravity.END }
            header.addView(android.widget.TextView(this).apply {
                text = label
                layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f)
            })
            header.addView(tv)
            header.setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
            val sb = android.widget.SeekBar(this).apply {
                this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, f: Boolean) {
                        val v = p + min; tv.text = v.toString(); onChange(v); applySubStyle()
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            }
            layout.addView(header); layout.addView(sb)
        }
        layout.addView(com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Custom font"; isAllCaps = false
            cornerRadius = (24 * resources.displayMetrics.density).toInt()
            setOnClickListener { pickFile(4102) }
        })
        slider("Size", 10, 40, prefs.subSize) { prefs.subSize = it }
        slider("Bottom distance (%)", 0, 40, prefs.subBottom) { prefs.subBottom = it }
        slider("Bold size", 0, 3, prefs.subBoldSize) { prefs.subBoldSize = it }
        slider("Outline size", 0, 10, prefs.subOutlineSize) { prefs.subOutlineSize = it }
        slider("Background size", 0, 30, prefs.subBgSize) { prefs.subBgSize = it }
        slider("Background opacity (%)", 0, 100, prefs.subBgOpacity) { prefs.subBgOpacity = it }
        layout.addView(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            addView(android.widget.CheckBox(this@PlayerActivity).apply {
                text = "Bold"; isChecked = prefs.subBold
                layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f)
                setOnCheckedChangeListener { _, c -> prefs.subBold = c; applySubStyle() }
            })
            addView(android.widget.CheckBox(this@PlayerActivity).apply {
                text = "Outline"; isChecked = prefs.subOutline
                layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f)
                setOnCheckedChangeListener { _, c -> prefs.subOutline = c; applySubStyle() }
            })
        })
        val colors = arrayOf("White", "Yellow", "Cyan", "Green")
        layout.addView(android.widget.TextView(this).apply { text = "Color" })
        layout.addView(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            colors.forEachIndexed { pos, name ->
                addView(com.google.android.material.chip.Chip(this@PlayerActivity).apply {
                    text = name; isCheckable = true; isChecked = prefs.subColor == pos
                    setOnClickListener {
                        prefs.subColor = pos; applySubStyle()
                        for (j in 0 until (parent as android.widget.LinearLayout).childCount) {
                            ((parent as android.widget.LinearLayout).getChildAt(j) as com.google.android.material.chip.Chip).isChecked = j == pos
                        }
                    }
                })
            }
        })
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Atur subtitle")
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
        val pos = player?.currentPosition ?: 0L
        val play = player?.playWhenReady ?: true
        val speed = player?.playbackParameters?.speed ?: 1f
        Thread {
        try {
            var name = "picked.srt"
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
            val dir = File(cacheDir, "subtitle"); dir.mkdirs()
            val out = File(dir, name)
            contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            runOnUiThread {
                if (requestCode == 4101) { externalSub = out.absolutePath; subEnabled = true; toast("Subtitle: $name"); start(pos, play, speed) }
                else if (requestCode == 4102) { fontPath = out.absolutePath; applySubStyle() }
            }
        } catch (e: Exception) { runOnUiThread { toast("Failed: ${e.message}") } }
        }.start()
    }

    override fun onDestroy() {
        slideshowRunnable?.let { handler.removeCallbacks(it) }
        handler.removeCallbacks(progressRunnable)
        player?.release()
        super.onDestroy()
    }
}

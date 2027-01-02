package go.ogallery
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.*
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.jdtech.mpv.MPVLib
import dev.jdtech.mpv.MPVLib.MpvFormat
import go.ogallery.databinding.ActivityPlayerBinding
import java.io.File
class PlayerActivity : AppCompatActivity(), MPVLib.EventObserver {
    private lateinit var b: ActivityPlayerBinding
    private lateinit var prefs: Prefs
    private var mpv: MPVLib? = null
    private var paths: List<String> = emptyList()
    private var index = 0
    private var bottomScrimBg: android.graphics.drawable.Drawable? = null
    private var barsVisible = true
    private var subEnabled = false
    private var lastSid = 1
    private var repeatMode = 0
    private var sleepEndAtMs = 0L
    private var sleepMenuItem: android.view.MenuItem? = null
    // Tipe eksplisit: sleepTick dan sleepRunnable saling mereferensikan, tanpa ini
    // type inference Kotlin rekursif dan compile gagal.
    private val sleepTick: Runnable = object : Runnable { override fun run() { sleepMenuItem?.title = sleepLabel(); if (sleepEndAtMs > 0 && SystemClock.elapsedRealtime() >= sleepEndAtMs) sleepRunnable.run() else handler.postDelayed(this, 1000) } }
    private var sleepEndOfVideo = false
    private val sleepRunnable: Runnable = Runnable { sleepEndAtMs = 0L; sleepEndOfVideo = false; handler.removeCallbacks(sleepTick); toast("Sleep timer finished"); finishAffinity() }
    private var eofGuard = false
    private val shuffleQueue = mutableListOf<Int>()
    private var speed = 1f
    private var aspectMode = 0
    private var decoderMode: String? = null
    private var externalSub: String? = null; private var externalSubFor: String? = null; private var externalSubActive = false
    private var currentSubCodec = ""; private var savedPortraitTopInset = 0
    private var loadedPath: String? = null; private var savedPos = 0.0; private var savedPaused = false
    // Pembeda rotasi vs picker/background: rotasi ditangani configChanges tanpa
    // onPause, picker/background selalu onPause dulu. Surface yang hilang saat
    // resumed (rotasi) cukup attach ulang; yang hilang saat tidak resumed
    // (picker/background) membuat vo nyangkut di surface mati -> harus reload.
    private var activityResumed = false; private var surfaceLostWhileResumed = false
    private var seeking = false
    // Restore posisi setelah loadfile (ganti decoder / recreate / reload surface):
    // diterapkan saat event FILE_LOADED, bukan tebakan waktu.
    // pendingRestoreFor = path tujuannya.
    private var pendingRestorePos: Double? = null; private var pendingRestorePaused = false
    private var pendingRestoreFor: String? = null; private var pendingRestoreToast: String? = null
    private var pendingRestoreExact = false
    private var contentFd: android.os.ParcelFileDescriptor? = null
    private val hideToastRunnable = Runnable { b.seekToast.animate().cancel(); b.seekToast.animate().alpha(0f).setDuration(100L).withEndAction { b.seekToast.visibility = View.GONE }.start() }
    private var fontPath: String? = null
    private var muted = false
    // Rename menunggu izin tulis sistem (createWriteRequest, request 4103).
    private var pendingRenamePath: String? = null
    private var pendingRenameName: String? = null
    private var pendingRenameIndex = -1
    private var holdRunnable: Runnable? = null
    private var singleTapRunnable: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val progress = object : Runnable {
        override fun run() {
            val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0
            val dur = mpv?.getPropertyDouble("duration") ?: 0.0
            if (dur > 0) b.seek.max = (dur * 1000).toInt().coerceAtLeast(1)
            if (!seeking) { if (dur > 0) b.seek.progress = (pos * 1000).toInt().coerceIn(0, b.seek.max); b.time.text = fmt((pos * 1000).toLong()) }
            b.duration.text = fmt((dur * 1000).toLong())
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = Prefs(this); b = ActivityPlayerBinding.inflate(layoutInflater); setContentView(b.root); androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false); applyCutoutMode(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Daftar besar dikirim lewat file internal (lihat MainActivity.play), bukan extra intent.
        paths = intent.getStringExtra("playlistFile")?.let { f ->
            try { File(f).readText().split("\u0000").filter { it.isNotEmpty() } } catch (_: Exception) { null }
        }?.takeIf { it.isNotEmpty() }
            ?: intent.getStringArrayListExtra("paths")
            ?: listOfNotNull(intent.data?.let { if (it.scheme == "content") it.toString() else it.path })
        index = intent.getIntExtra("index", 0).coerceIn(0, (paths.size - 1).coerceAtLeast(0))
        val sameFolder = paths.getOrNull(index)?.substringBeforeLast('/')
        if (sameFolder != null) { val cur = paths[index]; paths = paths.filter { it.substringBeforeLast('/') == sameFolder }; index = paths.indexOf(cur).coerceAtLeast(0) }
        if (s != null && paths.isNotEmpty()) {
            index = s.getInt("index", index).coerceIn(0, paths.size - 1)
            val rp = s.getDouble("pos", 0.0)
            if (rp > 0) { pendingRestorePos = rp; pendingRestorePaused = s.getBoolean("paused", false); pendingRestoreFor = paths[index] }
        }
        repeatMode = prefs.repeatDefault
        applyBars(resources.configuration); applyImmersive(); setupInsets()
        b.btnBack.setOnClickListener { finish() }
        b.btnPlay.setOnClickListener { togglePlay() }
        b.btnPrev.setOnClickListener { move(-1) }; b.btnNext.setOnClickListener { move(1) }
        b.btnInfo.setOnClickListener { cycleRepeat() }
        b.btnVolume.setOnClickListener { muted = !muted; mpv?.setPropertyBoolean("mute", muted); toast(if (muted) "Mute" else "Volume") }
        b.btnHide.alpha = 0.5f
        b.btnHide.setOnClickListener { toggleSub() }
        b.btnHide.setOnLongClickListener { showSubtitleMenu(); true }
        b.btnMenu.setOnClickListener { showMenu(it) }
        bottomScrimBg = b.bottomBar.background; applyGradientVisibility(); setupGestures()
        b.seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) b.time.text = fmt(progress.toLong()) }; override fun onStartTrackingTouch(sb: android.widget.SeekBar?) { seeking = true }; override fun onStopTrackingTouch(sb: android.widget.SeekBar?) { seeking = false; mpv?.setPropertyDouble("time-pos", (sb?.progress ?: 0) / 1000.0) } })
        initMpv(); handler.removeCallbacks(progress); handler.post(progress)
    }
    private fun initMpv() {
        mpv = MPVLib.create(this)
        mpv?.apply {
            setOptionString("ao", "audiotrack,opensles"); setOptionString("vo", "gpu"); setOptionString("gpu-context", "android")
            setOptionString("hwdec", hwdec()); setOptionString("sub-auto", "fuzzy")
            setOptionString("embeddedfonts", "yes"); setOptionString("sub-ass-override", "no")
            setOptionString("sid", "no"); setOptionString("keep-open", "yes")
            setOptionString("cache", "no"); setOptionString("demuxer-readahead-secs", "2")
            setOptionString("hr-seek", "no"); setOptionString("hr-seek-framedrop", "yes")
            setOptionString("vd-lavc-fast", "yes"); setOptionString("sub-use-margins", "yes")
            setOptionString("sub-scale-by-window", "no")
            init(); addObserver(this@PlayerActivity); observeProperty("sub-text", MpvFormat.MPV_FORMAT_STRING); observeProperty("eof-reached", MpvFormat.MPV_FORMAT_FLAG)
        }
        b.mpvSurface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                mpv?.attachSurface(h.surface)
                if (loadedPath != null && loadedPath == paths.getOrNull(index)) {
                    if (surfaceLostWhileResumed) {
                        // Rotasi/layout saat foreground: vo masih hidup, cukup
                        // attach ulang + pulihkan pause, tanpa reload/kedip.
                        val eof = mpv?.getPropertyBoolean("eof-reached") ?: false
                        val paused = savedPaused || eof
                        mpv?.setPropertyBoolean("pause", paused)
                        b.btnPlay.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
                    } else {
                        // Balik dari picker/background: vo terikat surface lama
                        // yang mati dan reinit vo tidak cukup (terbukti blank di
                        // device) -> reload file + restore posisi/pause.
                        reloadCurrent()
                    }
                } else loadCurrent()
            }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) { mpv?.setPropertyString("android-surface-size", "${w}x$ht") }
            override fun surfaceDestroyed(h: SurfaceHolder) {
                surfaceLostWhileResumed = activityResumed
                if (loadedPath != null) {
                    savedPos = mpv?.getPropertyDouble("time-pos") ?: savedPos
                    savedPaused = mpv?.getPropertyBoolean("pause") ?: savedPaused
                }
                mpv?.detachSurface()
            }
        })
    }
    // Reload file yang sama setelah surface hancur di picker/background, lalu
    // restore posisi/pause saat FILE_LOADED (mekanisme pendingRestore batch 3).
    // Posisi diambil live dari mpv: saat background play audio terus jalan,
    // savedPos dari surfaceDestroyed sudah basi. Subtitle eksternal aktif
    // di-re-add oleh loadCurrent; fd content:// dibuka ulang oleh loadTarget.
    private fun reloadCurrent() {
        val path = paths.getOrNull(index) ?: return
        val eof = mpv?.getPropertyBoolean("eof-reached") ?: false
        var pos = mpv?.getPropertyDouble("time-pos") ?: savedPos
        val paused = (mpv?.getPropertyBoolean("pause") ?: savedPaused) || eof
        if (eof) {
            // Jangan seek persis ke akhir: eof-reached bisa memicu next/repeat.
            // Mundur sedikit, tetap pause di frame dekat akhir.
            val dur = mpv?.getPropertyDouble("duration") ?: 0.0
            pos = if (dur > 0.5) minOf(pos, dur - 0.5) else (pos - 0.5).coerceAtLeast(0.0)
        }
        pendingRestorePos = pos.coerceAtLeast(0.0); pendingRestorePaused = paused
        pendingRestoreFor = path; pendingRestoreToast = null; pendingRestoreExact = true
        // Tahan pause selama reload agar tidak ada audio/frame dari awal file;
        // applyPendingRestore mengembalikan state pause aslinya.
        mpv?.setPropertyBoolean("pause", true)
        loadCurrent(keepState = true)
        // Fallback kalau event FILE_LOADED tidak datang (file gagal load dsb);
        // pending sudah dibersihkan loadCurrent bila user pindah video.
        handler.postDelayed({ applyPendingRestore() }, 3000)
    }
    private fun hwdec() = when (decoderMode ?: prefs.defaultDecoder) { "hw" -> "mediacodec"; "sw" -> "no"; else -> "mediacodec-copy" }
    // content:// tidak punya path file: buka fd dan kasih mpv fd://N.
    // fd harus tetap terbuka selama file diputar, ditutup saat ganti file/destroy.
    private fun loadTarget(path: String): String {
        val old = contentFd; contentFd = null
        // mpv memproses loadfile async: fd lama jangan ditutup sebelum replace jalan.
        if (old != null) handler.postDelayed({ try { old.close() } catch (_: Exception) {} }, 1000)
        if (!path.startsWith("content://")) return path
        return try {
            val fd = contentResolver.openFileDescriptor(android.net.Uri.parse(path), "r")
            if (fd == null) path else { contentFd = fd; "fd://" + fd.fd }
        } catch (_: Exception) { path }
    }
    private fun displayName(path: String): String {
        if (!path.startsWith("content://")) return File(path).name
        return try {
            contentResolver.query(android.net.Uri.parse(path), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Video"
        } catch (_: Exception) { "Video" }
    }
    // keepState = reload file yang sama (surface picker/background): bars tidak
    // dimunculkan paksa dan playback ditahan pause sampai pendingRestore jalan.
    private fun loadCurrent(keepState: Boolean = false) { eofGuard = false
        if (!keepState) { barsVisible = true; listOf(b.topBar, b.bottomBar).forEach { it.animate().cancel(); it.alpha = 1f; it.visibility = android.view.View.VISIBLE }; applyGradientVisibility() }
        if (paths.isEmpty()) return
        val path = paths[index]; b.title.text = displayName(path)
        loadedPath = path; savedPos = 0.0; savedPaused = false
        if (pendingRestoreFor != path) { pendingRestorePos = null; pendingRestoreFor = null; pendingRestoreToast = null; pendingRestoreExact = false }
        // State subtitle per-video: codec lama tidak boleh bocor ke video berikutnya,
        // subtitle eksternal hanya untuk video saat ia dipilih.
        currentSubCodec = ""
        if (externalSubFor != path) { externalSub = null; externalSubFor = null; externalSubActive = false }
        mpv?.setPropertyString("hwdec", hwdec())
        mpv?.command(arrayOf("loadfile", loadTarget(path), "replace"))
        val ext = externalSub
        if (subEnabled && externalSubActive && ext != null) {
            mpv?.command(arrayOf("sub-add", ext, "select"))
            applySubStyle(File(ext).extension)
        } else {
            mpv?.setPropertyString("sid", if (subEnabled) lastSid.toString() else "no")
            applySubStyle()
        }
        if (keepState) {
            mpv?.setPropertyBoolean("pause", true)
            b.btnPlay.setImageResource(if (pendingRestorePaused) R.drawable.ic_play else R.drawable.ic_pause)
        } else { mpv?.setPropertyBoolean("pause", false); b.btnPlay.setImageResource(R.drawable.ic_pause) }
        applyRepeat()
    }
    private fun togglePlay() {
        val paused = mpv?.getPropertyBoolean("pause") ?: false
        mpv?.setPropertyBoolean("pause", !paused)
        b.btnPlay.setImageResource(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
    }
    private fun move(d: Int) {
        if (paths.isEmpty()) return
        if (repeatMode == 3 && paths.size > 1) {
            if (shuffleQueue.isEmpty()) shuffleQueue.addAll(paths.indices.filter { it != index }.shuffled())
            index = shuffleQueue.removeAt(0); loadCurrent(); return
        }
        var n = index + d
        if (repeatMode == 2) n = (n + paths.size) % paths.size
        if (n in paths.indices) { index = n; loadCurrent() }
    }
    private fun cycleRepeat() { repeatMode = (repeatMode + 1) % 4; prefs.repeatDefault = repeatMode; shuffleQueue.clear(); applyRepeat(); toast(arrayOf("Repeat off","Repeat one","Repeat all","Shuffle")[repeatMode]) }
    private fun applyRepeat() {
        mpv?.setPropertyString("loop-file", if (repeatMode == 1) "inf" else "no")
        b.btnInfo.setImageResource(when (repeatMode) { 1 -> R.drawable.ic_repeat_one; 2 -> R.drawable.ic_repeat_all; 3 -> R.drawable.ic_shuffle; else -> R.drawable.ic_repeat })
        b.btnInfo.alpha = if (repeatMode == 0) 0.5f else 1f
    }
    private fun toggleSub() {
        subEnabled = !subEnabled; b.btnHide.alpha = if (subEnabled) 1f else 0.5f
        val ext = externalSub
        if (subEnabled && externalSubActive && ext != null) {
            mpv?.command(arrayOf("sub-add", ext, "select")); applySubStyle(File(ext).extension)
        } else {
            mpv?.setPropertyString("sid", if (subEnabled) lastSid.toString() else "no")
            applySubStyle(currentSubCodec)
        }
        toast(if (subEnabled) "Subtitle on" else "Subtitle off")
    }
    private fun showSubtitleMenu() {
        MaterialAlertDialogBuilder(this).setTitle("Subtitle")
            .setItems(arrayOf("Pilih trek subtitle", "File subtitle", "Atur subtitle")) { _, i ->
                when (i) { 0 -> showTrackPicker(); 1 -> pickFile(4101); else -> showSubtitleCustomize() }
            }.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun showTrackPicker() {
        val count = mpv?.getPropertyInt("track-list/count") ?: 0
        val labels = mutableListOf("Mati"); val ids = mutableListOf(-1); val codecs = mutableListOf("")
        for (i in 0 until count) {
            if (mpv?.getPropertyString("track-list/$i/type") != "sub") continue
            val id = mpv?.getPropertyInt("track-list/$i/id") ?: continue
            val codec = mpv?.getPropertyString("track-list/$i/codec") ?: "sub"
            labels.add(listOfNotNull(mpv?.getPropertyString("track-list/$i/title"), mpv?.getPropertyString("track-list/$i/lang"), "[${codec.uppercase()}]").joinToString(" · "))
            ids.add(id); codecs.add(codec)
        }
        if (externalSubFor == paths.getOrNull(index)) externalSub?.let { labels.add(File(it).name); ids.add(-2); codecs.add(File(it).extension) }
        MaterialAlertDialogBuilder(this).setTitle("Pilih trek subtitle")
            .setSingleChoiceItems(labels.toTypedArray(), if (!subEnabled) 0 else ids.indexOf(if (externalSubActive) -2 else lastSid).coerceAtLeast(0)) { d, i ->
                when (ids[i]) {
                    -1 -> { subEnabled = false; mpv?.setPropertyString("sid", "no") }
                    -2 -> { subEnabled = true; externalSubActive = true; externalSub?.let { mpv?.command(arrayOf("sub-add", it, "select")); applySubStyle(File(it).extension) } }
                    else -> { subEnabled = true; externalSubActive = false; lastSid = ids[i]; mpv?.setPropertyInt("sid", ids[i]); applySubStyle(codecs[i]) }
                }
                b.btnHide.alpha = if (subEnabled) 1f else 0.5f; d.dismiss()
            }.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun applyCutoutMode(isLandscape: Boolean) {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isLandscape) hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            else show(WindowInsetsCompat.Type.statusBars())
        }
    }
    private fun isRichSub(): Boolean {
        val codec = currentSubCodec.ifEmpty { mpv?.getPropertyString("current-tracks/sub/codec") ?: "" }.lowercase()
        val ext = if (externalSubActive) externalSub?.let { File(it).extension.lowercase() } ?: "" else ""
        return codec in listOf("ass","ssa","ttml","xml") || ext in listOf("ass","ssa","ttml","xml")
    }
    private fun applySubStyle(codec: String = currentSubCodec) {
        if (codec.isNotEmpty()) currentSubCodec = codec
        val rich = isRichSub()
        if (!subEnabled || rich) { b.subCustom.text = ""; b.subCustom.visibility = View.GONE; b.subCustom.invalidate(); if (!subEnabled) return }
        if (rich) {
            b.subCustom.visibility = View.GONE
            mpv?.setPropertyString("sub-visibility", "yes")
            mpv?.setPropertyString("sub-ass-override", "no"); mpv?.setPropertyString("embeddedfonts", "yes")
            mpv?.setPropertyString("sub-color", "#FFFFFFFF"); mpv?.setPropertyString("sub-border-color", "#FF000000")
        } else {
            mpv?.setPropertyString("sub-visibility", "yes")
            mpv?.setPropertyString("sub-color", "#00000000"); mpv?.setPropertyString("sub-border-color", "#00000000")
            mpv?.setPropertyString("sub-shadow-color", "#00000000"); mpv?.setPropertyString("sub-back-color", "#00000000")
            mpv?.setPropertyString("sub-border-size", "0"); mpv?.setPropertyString("sub-shadow-offset", "0")
            b.subCustom.visibility = if (subEnabled) View.VISIBLE else View.GONE
            b.subCustom.apply {
                textSizeSp = prefs.subSize.toFloat(); bottomPercent = prefs.subBottom
                bold = prefs.subBold; boldSize = prefs.subBoldSize
                outlineSize = if (prefs.subOutline || prefs.subOutlineSize > 0) prefs.subOutlineSize else 0
                bgSize = prefs.subBgSize; bgOpacity = prefs.subBgOpacity
                color = intArrayOf(android.graphics.Color.WHITE, android.graphics.Color.YELLOW, android.graphics.Color.CYAN, android.graphics.Color.GREEN)[prefs.subColor]
                fontFile = fontPath; invalidate()
            }
        }
    }
    private fun isInVerticalSafeZone(y: Float, viewHeight: Int): Boolean {
        val d = resources.displayMetrics.density
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        var safeTop = if (land) 48f * d else 72f * d
        var safeBottom = 84f * d
        if (b.topBar.visibility == android.view.View.VISIBLE) safeTop = maxOf(safeTop, b.topBar.bottom.toFloat())
        if (b.bottomBar.visibility == android.view.View.VISIBLE) safeBottom = maxOf(safeBottom, (viewHeight - b.bottomBar.top).toFloat())
        return y in safeTop..(viewHeight - safeBottom)
    }
    private fun setupGestures() {
        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f
        var downTime = 0L; var lastTap = 0L; var holding = false; var curBrightness = 0.5f
        // Disambiguasi per sentuhan: swipe dan hold-2x saling eksklusif.
        // Gerak melewati threshold sebelum hold terpicu -> hold batal, swipe jalan.
        // Hold terpicu duluan (jari diam) -> swipe mati untuk sentuhan ini.
        var swiping = false; var moved = false
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        b.gestureView.setOnTouchListener { v, e ->
            val threshold = 32 * resources.displayMetrics.density
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { if (!isInVerticalSafeZone(e.y, v.height)) return@setOnTouchListener false
                    downX = e.x; downY = e.y; startX = e.x; startY = e.y; downTime = System.currentTimeMillis()
                    swiping = false; moved = false; holding = false
                    singleTapRunnable?.let { handler.removeCallbacks(it) }
                    curBrightness = window.attributes.screenBrightness.takeIf { it >= 0f }
                        ?: (try { android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { 0.5f }).coerceIn(0.01f, 1f)
                    if (prefs.holdSpeed && (e.x < v.width * 0.25f || e.x > v.width * 0.75f)) {
                        val r = Runnable { if (!swiping && !moved) { holding = true; mpv?.setPropertyDouble("speed", 2.0); toast("2x") } }
                        holdRunnable = r; handler.postDelayed(r, 400)
                    }; true }
                MotionEvent.ACTION_MOVE -> {
                    val totalDy = startY - e.y; val totalDx = e.x - startX
                    if (!holding && !swiping && (kotlin.math.abs(totalDy) > threshold || kotlin.math.abs(totalDx) > threshold)) {
                        // Gerakan nyata: hold-2x batal untuk sentuhan ini.
                        moved = true
                        holdRunnable?.let { handler.removeCallbacks(it) }; holdRunnable = null
                        if (prefs.swipeVolumeBrightness && kotlin.math.abs(totalDy) >= kotlin.math.abs(totalDx)) {
                            swiping = true; downY = e.y
                        }
                    }
                    if (swiping) {
                        val dy = downY - e.y
                        if (kotlin.math.abs(dy) > threshold) {
                            if (startX > v.width / 2) { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (dy > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0); toast("Volume " + (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) + "%") }
                            else { curBrightness = (curBrightness + if (dy > 0) 0.05f else -0.05f).coerceIn(0.01f, 1f); val lp = window.attributes; lp.screenBrightness = curBrightness; window.attributes = lp; toast("Brightness " + (curBrightness * 100).toInt() + "%") }
                            downY = e.y
                        }
                    }; true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holdRunnable?.let { handler.removeCallbacks(it) }; holdRunnable = null
                    if (holding) { holding = false; mpv?.setPropertyDouble("speed", speed.toDouble()); toast("${speed}x"); return@setOnTouchListener true }
                    if (swiping || moved) { swiping = false; moved = false; return@setOnTouchListener true }
                    val now = System.currentTimeMillis(); val quick = now - downTime < 300
                    if (quick && prefs.tapSide && e.x < v.width * 0.10f) move(-1)
                    else if (quick && prefs.tapSide && e.x > v.width * 0.90f) move(1)
                    else if (quick && now - lastTap < 350) {
                        if (e.x in v.width * 0.10f..v.width * 0.25f) { mpv?.command(arrayOf("seek", (-prefs.tapSeconds).toString(), "relative")); toast("-${prefs.tapSeconds}s") }
                        else if (e.x in v.width * 0.75f..v.width * 0.90f) { mpv?.command(arrayOf("seek", prefs.tapSeconds.toString(), "relative")); toast("+${prefs.tapSeconds}s") }
                        else toggleBars()
                        lastTap = 0
                    } else if (quick) { lastTap = now; val r = Runnable { if (lastTap == now) toggleBars() }; singleTapRunnable = r; handler.postDelayed(r, 360) }
                    true }
                else -> true
            }
        }
    }
    
    
    private fun showRoundedMenu(anchor: View, items: List<Pair<String, () -> Unit>>, dark: Boolean = false) { M3Menu.show(this, anchor, items, dark) { window.decorView.post { applyImmersive() } } }
    private fun showMenu(anchor: View) {
        val titles = listOf("Change orientation","Aspect ratio: ${aspectLabel()}","Speed",sleepLabel(),"Decoder: ${decoderLabel()} (aktif: ${mpv?.getPropertyString("hwdec-current") ?: hwdec()})")
        showRoundedMenu(anchor, titles.map { title -> title to { onMenuTitle(title) } }, dark = true)
    }
    private fun onMenuTitle(title: String) {
            when (title.substringBefore(':')) {
                "Rename" -> rename(); "Speed" -> speedPicker(); "Aspect ratio" -> cycleAspect()
                "Change orientation" -> requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                "Sleep timer" -> sleepTimerDialog(); "Decoder" -> decoderPicker()
            }
    }
    private fun sleepLabel(): String {
        if (sleepEndAtMs == -1L) return "Sleep timer: End"
        if (sleepEndAtMs <= 0L) return "Sleep timer"
        val remSec = ((sleepEndAtMs - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
        return String.format("Sleep timer: %02d:%02d", remSec / 60L, remSec % 60L)
    }
    private fun sleepTimerDialog() {
        val labels = arrayOf("Off","5 minutes","15 minutes","30 minutes","45 minutes","60 minutes","End of video")
        MaterialAlertDialogBuilder(this).setTitle("Sleep timer").setItems(labels) { _, i ->
            handler.removeCallbacks(sleepRunnable); handler.removeCallbacks(sleepTick); sleepEndOfVideo = i == 6
            sleepEndAtMs = when(i){0->0L;6->-1L;else->SystemClock.elapsedRealtime() + listOf(5,15,30,45,60)[i-1] * 60000L - 1000L}
            if (i in 1..5) { handler.postDelayed(sleepRunnable, listOf(5,15,30,45,60)[i-1] * 60000L); handler.postDelayed(sleepTick, 1000) }
            toast("Sleep timer " + labels[i])
        }.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun decoderLabel() = when (decoderMode ?: prefs.defaultDecoder) { "hw" -> "HW Direct"; "sw" -> "SW"; else -> "HW Copy" }
    private fun decoderPicker() {
        val labels = arrayOf("HW Direct (mediacodec)","HW Copy (mediacodec-copy)","SW (Software)"); val values = arrayOf("hw","hw_plus","sw")
        MaterialAlertDialogBuilder(this).setTitle("Decoder").setSingleChoiceItems(labels, values.indexOf(decoderMode ?: prefs.defaultDecoder)) { d, i ->
            decoderMode = values[i]
            val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0
            val paused = mpv?.getPropertyBoolean("pause") ?: false
            mpv?.setPropertyString("hwdec", hwdec())
            val curPath = paths.getOrNull(index) ?: run { d.dismiss(); return@setSingleChoiceItems }
            pendingRestorePos = pos; pendingRestorePaused = paused; pendingRestoreFor = curPath
            pendingRestoreToast = "Decoder: ${decoderLabel()}"
            mpv?.command(arrayOf("loadfile", loadTarget(curPath), "replace"))
            // Fallback kalau event FILE_LOADED tidak datang (file gagal load dsb).
            handler.postDelayed({ applyPendingRestore() }, 3000)
            d.dismiss()
        }.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun speedPicker() {
        val values = floatArrayOf(0.25f,0.5f,0.75f,1f,1.25f,1.5f,2f,2.5f,3f)
        MaterialAlertDialogBuilder(this).setTitle("Speed").setSingleChoiceItems(values.map { "${it}x" }.toTypedArray(), values.toList().indexOf(speed)) { d, i ->
            speed = values[i]; mpv?.setPropertyDouble("speed", speed.toDouble()); d.dismiss()
        }.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun aspectLabel() = arrayOf("Fit","Fill","Zoom")[aspectMode]
    // Sekali tekan langsung cycle Fit -> Zoom -> Fill -> Fit (tanpa picker).
    // Indeks lama dipertahankan: 0=Fit, 1=Fill, 2=Zoom; Fill/Zoom panscan=1.
    private fun cycleAspect() {
        aspectMode = when (aspectMode) { 0 -> 2; 2 -> 1; else -> 0 }
        mpv?.setPropertyDouble("panscan", if (aspectMode == 0) 0.0 else 1.0)
        toast("Aspect ratio: ${aspectLabel()}")
    }
    private fun rename() {
        val curPath = paths.getOrNull(index) ?: return
        if (curPath.startsWith("content://")) { toast("Rename tidak tersedia untuk video dari aplikasi lain"); return }
        val file = File(curPath); val input = EditText(this).apply { setText(file.nameWithoutExtension) }
        MaterialAlertDialogBuilder(this).setTitle("Rename").setView(input).setPositiveButton("OK") { _, _ ->
            val base = input.text.toString().trim()
            if (base.isEmpty() || base == "." || base == ".." || base.contains('/') || base.contains('\\')) { toast("Nama tidak valid"); return@setPositiveButton }
            val newName = if (file.extension.isEmpty()) base else base + "." + file.extension
            if (newName == file.name) return@setPositiveButton
            doRename(curPath, index, newName, allowPermissionRequest = true)
        }.setNegativeButton("Cancel", null).show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }

    // Rename lewat MediaStore (lihat MainActivity.doRename): update
    // DISPLAY_NAME, sistem yang me-rename file fisik; media bukan milik
    // aplikasi butuh izin tulis sekali via dialog sistem, lalu update diulangi.
    private fun doRename(curPath: String, atIndex: Int, newName: String, allowPermissionRequest: Boolean) {
        Thread {
            val file = File(curPath); val dest = File(file.parent, newName)
            fun fail(msg: String) = runOnUiThread { toast(msg) }
            fun success(newPath: String) = runOnUiThread {
                if (paths.getOrNull(atIndex) == curPath)
                    paths = paths.toMutableList().also { it[atIndex] = newPath }
                if (loadedPath == curPath) loadedPath = newPath
                if (externalSubFor == curPath) externalSubFor = newPath
                if (pendingRestoreFor == curPath) pendingRestoreFor = newPath
                if (paths.getOrNull(index) == newPath) b.title.text = File(newPath).name
                toast("Renamed")
            }
            if (dest.exists() && !dest.absolutePath.equals(file.absolutePath, ignoreCase = true)) {
                fail("Rename failed: nama sudah dipakai"); return@Thread
            }
            var id = 0L
            try {
                contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.MediaStore.Video.Media._ID),
                    android.provider.MediaStore.Video.Media.DATA + "=?", arrayOf(curPath), null)
                    ?.use { c -> if (c.moveToFirst()) id = c.getLong(0) }
            } catch (_: Exception) {}
            if (Build.VERSION.SDK_INT < 29 || id <= 0) {
                // API lama / file tidak terindeks MediaStore: renameTo langsung.
                val ok = try { file.renameTo(dest) } catch (_: Exception) { false }
                if (ok) {
                    try {
                        val values = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Video.Media.DATA, dest.absolutePath)
                            put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, newName)
                        }
                        if (id > 0) contentResolver.update(
                            android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id), values, null, null)
                        else contentResolver.update(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values,
                            android.provider.MediaStore.Video.Media.DATA + "=?", arrayOf(curPath))
                    } catch (_: Exception) {}
                    android.media.MediaScannerConnection.scanFile(this, arrayOf(dest.absolutePath), null, null)
                    success(dest.absolutePath)
                } else fail("Rename failed")
                return@Thread
            }
            val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
            try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, newName)
                }
                val rows = contentResolver.update(uri, values, null, null)
                if (rows > 0) {
                    // Ambil path aktual sesudah rename (sistem bisa menyesuaikan nama).
                    var newPath = dest.absolutePath
                    try {
                        contentResolver.query(uri, arrayOf(android.provider.MediaStore.Video.Media.DATA), null, null, null)
                            ?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { newPath = it } }
                    } catch (_: Exception) {}
                    success(newPath)
                } else fail("Rename failed")
            } catch (e: SecurityException) {
                if (!allowPermissionRequest) { fail("Rename failed: izin ditolak"); return@Thread }
                runOnUiThread {
                    pendingRenamePath = curPath; pendingRenameName = newName; pendingRenameIndex = atIndex
                    try {
                        val sender = if (Build.VERSION.SDK_INT >= 30)
                            android.provider.MediaStore.createWriteRequest(contentResolver, listOf(uri)).intentSender
                        else recoverableSender(e) ?: throw e
                        startIntentSenderForResult(sender, 4103, null, 0, 0, 0)
                    } catch (_: Exception) {
                        pendingRenamePath = null; pendingRenameName = null; pendingRenameIndex = -1
                        toast("Rename failed: izin ditolak")
                    }
                }
            } catch (e: Exception) {
                fail("Rename failed" + (e.message?.let { ": $it" } ?: ""))
            }
        }.start()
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
    private fun showSubtitleCustomize() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,24,48,24) }
        layout.addView(com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Custom font"; isAllCaps = false; cornerRadius = (24 * resources.displayMetrics.density).toInt()
            setOnClickListener { pickFile(4102) }
        })
        fun slider(label: String, min: Int, max: Int, value: Int, set: (Int) -> Unit) {
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0,(12*resources.displayMetrics.density).toInt(),0,0) }
            val tv = TextView(this).apply { text = value.toString(); gravity = Gravity.END; layoutParams = LinearLayout.LayoutParams(0,-2,1f) }
            header.addView(TextView(this).apply { text = label }); header.addView(tv); layout.addView(header)
            layout.addView(SeekBar(this).apply { this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) { val v=p+min; tv.text=v.toString(); set(v); applySubStyle() }
                    override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {}
                }) })
        }
        slider("Size",10,40,prefs.subSize){prefs.subSize=it}
        slider("Bottom distance (%)",0,40,prefs.subBottom){prefs.subBottom=it}
        slider("Bold size",0,3,prefs.subBoldSize){prefs.subBoldSize=it}
        slider("Outline size",0,10,prefs.subOutlineSize){prefs.subOutlineSize=it}
        slider("Background size",0,30,prefs.subBgSize){prefs.subBgSize=it}
        slider("Background opacity (%)",0,100,prefs.subBgOpacity){prefs.subBgOpacity=it}
        layout.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            addView(CheckBox(this@PlayerActivity).apply { text="Bold"; isChecked=prefs.subBold; layoutParams=LinearLayout.LayoutParams(0,-2,1f)
                setOnCheckedChangeListener{_,c->prefs.subBold=c;applySubStyle()} })
            addView(CheckBox(this@PlayerActivity).apply { text="Outline"; isChecked=prefs.subOutline; layoutParams=LinearLayout.LayoutParams(0,-2,1f)
                setOnCheckedChangeListener{_,c->prefs.subOutline=c;applySubStyle()} })
        })
        layout.addView(TextView(this).apply { text = "Color" })
        layout.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            arrayOf("White","Yellow","Cyan","Green").forEachIndexed { pos, name ->
                addView(com.google.android.material.chip.Chip(this@PlayerActivity).apply {
                    text=name; isCheckable=true; isChecked=prefs.subColor==pos
                    setOnClickListener { prefs.subColor=pos; applySubStyle()
                        for (j in 0 until (parent as LinearLayout).childCount) ((parent as LinearLayout).getChildAt(j) as com.google.android.material.chip.Chip).isChecked = j==pos }
                })
            }
        })
        MaterialAlertDialogBuilder(this).setTitle("Atur subtitle").setView(ScrollView(this).apply{addView(layout)}).setPositiveButton("OK"){_,_->applySubStyle()}.show().also { it.setOnDismissListener { window.decorView.post { applyImmersive() } } }
    }
    private fun pickFile(code: Int) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*" }, code) }
    @Deprecated("Deprecated") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req,res,data)
        if (req == 4103) {
            val path = pendingRenamePath; val name = pendingRenameName; val at = pendingRenameIndex
            pendingRenamePath = null; pendingRenameName = null; pendingRenameIndex = -1
            if (res == RESULT_OK && path != null && name != null) doRename(path, at, name, allowPermissionRequest = false)
            else toast("Rename dibatalkan")
            return
        }
        if (res != RESULT_OK) return
        val uri = data?.data ?: return
        Thread { try {
            var rawName = if (req == 4101) "picked.srt" else "picked.ttf"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) rawName = it.getString(0) ?: rawName }
            // Sanitasi: buang path (../), karakter aneh, dan titik di depan.
            val name = rawName.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifEmpty { if (req == 4101) "picked.srt" else "picked.ttf" }
            val ext = name.substringAfterLast('.', "").lowercase()
            val allowed = if (req == 4101) listOf("srt","ass","ssa","vtt","ttml","xml","sub") else listOf("ttf","otf")
            if (ext !in allowed) throw Exception("Format tidak didukung: .$ext")
            val dir = File(cacheDir, "subtitle").apply { mkdirs() }
            val out = File(dir, name)
            if (out.canonicalFile.parentFile != dir.canonicalFile) throw Exception("Nama file tidak valid")
            // Copy berbatas: subtitle maks 10MB, font maks 20MB.
            val maxBytes = if (req == 4101) 10L * 1024 * 1024 else 20L * 1024 * 1024
            contentResolver.openInputStream(uri)?.use { i ->
                out.outputStream().use { o ->
                    val buf = ByteArray(8192); var total = 0L
                    while (true) { val n = i.read(buf); if (n < 0) break; total += n
                        if (total > maxBytes) { o.close(); out.delete(); throw Exception("File terlalu besar") }
                        o.write(buf, 0, n) }
                }
            } ?: throw Exception("Tidak bisa membuka file")
            runOnUiThread {
                if (req == 4101) { externalSub = out.absolutePath; externalSubFor = paths.getOrNull(index); externalSubActive = true; subEnabled = true; b.btnHide.alpha = 1f; mpv?.command(arrayOf("sub-add", out.absolutePath, "select")); applySubStyle(out.extension); toast("Subtitle: $name") }
                else { fontPath = out.absolutePath; applySubStyle() }
            }
        } catch (e: Exception) { runOnUiThread { toast("Failed: ${e.message}") } } }.start()
    }
    private fun applyGradientVisibility() {
        if (prefs.hideFade) { b.scrimTopView.visibility = View.GONE; b.bottomBar.background = null }
        else { b.bottomBar.background = bottomScrimBg; b.scrimTopView.visibility = if (barsVisible) View.VISIBLE else View.GONE }
    }
    private fun setBarsVisible(show: Boolean, animate: Boolean = true) {
        if (barsVisible == show && animate) return
        barsVisible = show
        listOf(b.topBar, b.bottomBar).forEach { v ->
            v.animate().cancel()
            if (!animate) { v.alpha = if (show) 1f else 0f; v.visibility = if (show) View.VISIBLE else View.GONE }
            else if (show) { if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.visibility = View.VISIBLE }; v.animate().alpha(1f).setDuration(200L).start() }
            else v.animate().alpha(0f).setDuration(200L).withEndAction { if (!barsVisible) v.visibility = View.GONE }.start()
        }
    }
    private fun toggleBars() { applyGradientVisibility(); if (prefs.hideFade) { setBarsVisible(!barsVisible, true); return }
        listOf(b.topBar, b.bottomBar, b.scrimTopView).forEach { it.animate().cancel() }
        barsVisible = !barsVisible; val v = if (barsVisible) View.VISIBLE else View.GONE
        b.topBar.visibility = v; b.bottomBar.visibility = v
        b.scrimTopView.visibility = if (prefs.hideFade) View.GONE else v
        if (prefs.hideFade) b.bottomBar.background = null
    }
    private fun applyBars(c: Configuration) {
        val land = c.orientation == Configuration.ORIENTATION_LANDSCAPE; val d = resources.displayMetrics.density
        val stableTop = ViewCompat.getRootWindowInsets(b.root)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: 0
        if (!land && savedPortraitTopInset == 0 && stableTop > 0) savedPortraitTopInset = stableTop
        val topPad = if (land) (8*d).toInt() else (if (savedPortraitTopInset > 0) savedPortraitTopInset else (24*d).toInt()) + (12*d).toInt()
        b.topBar.setPadding((8*d).toInt(), topPad, (8*d).toInt(), 0)
        val sidePad = (8 * d).toInt(); val bottomPad = 10 * d; b.bottomBar.setPadding(sidePad, 0, sidePad, bottomPad.toInt())
    }
    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val topInset = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
            val land0 = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            if (!land0 && topInset > 0) savedPortraitTopInset = if (topInset > (48 * resources.displayMetrics.density).toInt()) (24 * resources.displayMetrics.density).toInt() else topInset
            applyBars(resources.configuration)
            val nav = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            var bottom = nav.bottom
            if (Build.VERSION.SDK_INT < 30 && bottom == 0 && resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                val id = resources.getIdentifier("navigation_bar_height","dimen","android"); if (id > 0) bottom = resources.getDimensionPixelSize(id)
            }
            val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val base = (10 * resources.displayMetrics.density).toInt()
            b.bottomBar.setPadding(b.bottomBar.paddingLeft,b.bottomBar.paddingTop,b.bottomBar.paddingRight,if(land) base else maxOf(base,bottom)); insets
        }; 
    }
    private fun showDialogImmersive(dialog: android.app.Dialog) { dialog.setOnDismissListener { window.decorView.post { applyImmersive() } }; dialog.show() }
    private fun applyImmersive() {
        if (!prefs.immersive) return
        @Suppress("DEPRECATION") window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars()); hide(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); applyCutoutMode(c.orientation == Configuration.ORIENTATION_LANDSCAPE); applyBars(c); applySubStyle(); ; applyImmersive() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) window.decorView.post { applyImmersive() } }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("index", index)
        out.putDouble("pos", mpv?.getPropertyDouble("time-pos") ?: savedPos)
        out.putBoolean("paused", mpv?.getPropertyBoolean("pause") ?: savedPaused)
    }
    override fun onResume() { super.onResume(); activityResumed = true; handler.removeCallbacks(progress); handler.post(progress); applyBars(resources.configuration); applyCutoutMode(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE); applyImmersive() }
    override fun onStop() { super.onStop(); if (prefs.backgroundPlay && mpv?.getPropertyBoolean("pause") == false) showMediaNotification() }
    private fun showMediaNotification() {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("playback","Playback",android.app.NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this,0,android.content.Intent(this,PlayerActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(this,"playback").setSmallIcon(R.drawable.ic_play)
            .setContentTitle(paths.getOrNull(index)?.let { displayName(it) } ?: "G'O Gallery").setContentIntent(open).setOngoing(true)
            .build()
        try { nm.notify(42,n) } catch (_: Exception) {}
    }
    override fun onPause() { super.onPause(); activityResumed = false; handler.removeCallbacks(progress); if (!prefs.backgroundPlay) { mpv?.setPropertyBoolean("pause", true); b.btnPlay.setImageResource(R.drawable.ic_play) } }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); getSystemService(android.app.NotificationManager::class.java).cancel(42); mpv?.removeObserver(this); mpv?.detachSurface(); mpv?.destroy(); mpv=null; contentFd?.let { try { it.close() } catch (_: Exception) {} }; contentFd = null; super.onDestroy() }
    override fun eventProperty(name: String) {}
    override fun eventProperty(name: String, value: Long) {}
    override fun eventProperty(name: String, value: Double) {}
    override fun eventProperty(name: String, value: Boolean) {
        if (name == "eof-reached" && value && !eofGuard) { eofGuard = true; runOnUiThread { onVideoEnded() } }
        if (name == "eof-reached" && !value) eofGuard = false
    }
    private fun onVideoEnded() { try { b.seek.progress = b.seek.max; b.time.text = b.duration.text } catch (_: Exception) {}
        if (sleepEndOfVideo) { sleepRunnable.run(); return }
        when (repeatMode) { 2, 3 -> move(1); else -> b.btnPlay.setImageResource(R.drawable.ic_play) }
    }
    override fun eventProperty(name: String, value: String) {
        if (name == "sub-text") runOnUiThread {
            if (!externalSubActive) {
                val c = mpv?.getPropertyString("current-tracks/sub/codec") ?: ""
                if (c.isNotEmpty() && c != currentSubCodec) applySubStyle(c)
            }
            if (!subEnabled || isRichSub()) {
                if (b.subCustom.text.isNotEmpty() || b.subCustom.visibility != View.GONE) {
                    b.subCustom.text = ""; b.subCustom.visibility = View.GONE; b.subCustom.invalidate()
                }
            } else { b.subCustom.visibility = View.VISIBLE; b.subCustom.text = value; b.subCustom.invalidate() }
        }
    }
    private fun applyPendingRestore() {
        val pos = pendingRestorePos ?: return
        val exact = pendingRestoreExact
        pendingRestorePos = null; pendingRestoreFor = null; pendingRestoreExact = false
        // Reload surface: seek exact agar posisi sedekat mungkin (hr-seek=no
        // membuat time-pos biasa melompat ke keyframe terdekat).
        if (pos > 0) {
            if (exact) mpv?.command(arrayOf("seek", pos.toString(), "absolute+exact"))
            else mpv?.setPropertyDouble("time-pos", pos)
        }
        mpv?.setPropertyBoolean("pause", pendingRestorePaused)
        b.btnPlay.setImageResource(if (pendingRestorePaused) R.drawable.ic_play else R.drawable.ic_pause)
        pendingRestoreToast?.let { toast("$it (aktif: ${mpv?.getPropertyString("hwdec-current") ?: hwdec()})") }
        pendingRestoreToast = null
    }
    override fun event(eventId: Int) {
        // MPV_EVENT_FILE_LOADED = 8: file baru siap, restore posisi decoder/recreate.
        // EOF tetap ditangani sekali lewat observer eof-reached + eofGuard.
        if (eventId == 8 && pendingRestorePos != null) runOnUiThread { applyPendingRestore() }
    }
    private fun toast(msg: String) {
        handler.removeCallbacks(hideToastRunnable); b.seekToast.animate().cancel(); b.seekToast.text = msg
        if (b.seekToast.visibility != View.VISIBLE) { b.seekToast.alpha = 0f; b.seekToast.visibility = View.VISIBLE; b.seekToast.animate().alpha(1f).setDuration(100L).start() }
        else b.seekToast.alpha = 1f
        handler.postDelayed(hideToastRunnable, 500L)
    }
    private fun fmt(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60) }
}

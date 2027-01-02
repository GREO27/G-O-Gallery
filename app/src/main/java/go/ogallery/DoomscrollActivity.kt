package go.ogallery
import android.graphics.SurfaceTexture
import android.os.*
import android.view.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.*
import dev.jdtech.mpv.MPVLib
import go.ogallery.databinding.ActivityDoomscrollBinding
import go.ogallery.databinding.ItemDoomscrollVideoBinding
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
class DoomscrollActivity : AppCompatActivity() {
    private lateinit var b: ActivityDoomscrollBinding
    private var paths: List<String> = emptyList()
    private var current = 0
    private var muted = false
    private var userPaused = false
    private val prefs by lazy { Prefs(this) }
    private var savedPortraitTopInset = 0
    private val pool = mutableMapOf<Int, MPVLib>()
    private val surfaces = mutableMapOf<Int, Surface>()
    private var lastFrameUpdateMs = 0L
    private var lastRecoverMs = 0L
    private val maxSlots = if (android.os.Build.VERSION.SDK_INT <= 27) 1 else 3
    private val slotOwner = mutableMapOf<Int, Int>()
    private val slotLock = Any()
    private val mpvExec = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val durations = mutableMapOf<Int, Double>()
    private val loadedPaths = mutableMapOf<Int, String>()
    private val textures = mutableMapOf<Int, SurfaceTexture>()
    private val handler = Handler(Looper.getMainLooper())
    private val progress = object : Runnable { override fun run() {
        val mpv = pool[current % maxSlots]
        val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0; val dur = mpv?.getPropertyDouble("duration") ?: 0.0
        if (dur > 0) durations[current] = dur
        if (dur > 0) b.seek.progress = (pos * 1000 / dur).toInt()
        b.time.text = fmt(pos) + " / " + fmt(dur)
        val nowMs = System.currentTimeMillis()
        if (mpv?.getPropertyBoolean("pause") == false && pos > 1.0 && lastFrameUpdateMs > 0 && nowMs - lastFrameUpdateMs > 1800 && nowMs - lastRecoverMs > 3000) {
            lastRecoverMs = nowMs; val tv = (b.pager.findViewHolderForAdapterPosition(current) as? Holder)?.vb?.texture; val w = tv?.width ?: 0; val h = tv?.height ?: 0; mpvExec.execute { if (w > 0 && h > 0) mpv.setPropertyString("android-surface-size", "${w}x$h"); mpv.command(arrayOf("seek","0","relative+exact")) }
        }
        handler.postDelayed(this, 500)
    } }
    // Return true bila slot benar-benar milik i sesudah panggilan ini.
    // Preload tetangga (i = current±1) boleh merebut slot dari posisi jauh
    // (owner lama sudah tidak terlihat) — inilah yang membuat transisi instan
    // sebelum slotOwner: frame pertama tetangga sudah ter-render saat digeser.
    // Yang dilarang hanya merebut slot video aktif (owner == current) dan
    // bind jauh saat fling (|i-current| > 1), sesuai temuan audit.
    private fun attachFor(i: Int, surface: Surface, w: Int, h: Int): Boolean {
        val slot = i % maxSlots
        if (maxSlots == 1 && i != current) return false
        if (kotlin.math.abs(i - current) > 1) return false
        val owner = slotOwner[slot]
        if (owner != null && owner != i && owner == current) return false
        val mpv = playerFor(i)
        if (owner != i) { mpv.detachSurface(); slotOwner[slot] = i }
        mpv.attachSurface(surface)
        if (w > 0 && h > 0) mpv.setPropertyString("android-surface-size", "${w}x$h")
        return true
    }
    private fun detachIfOwner(i: Int) {
        val slot = i % maxSlots
        if (slotOwner[slot] != i) return
        if (maxSlots == 1 && i == current) return
        pool[slot]?.setPropertyBoolean("pause", true)
        pool[slot]?.detachSurface()
        slotOwner.remove(slot)
    }
    inner class Holder(val vb: ItemDoomscrollVideoBinding) : RecyclerView.ViewHolder(vb.root)
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); b = ActivityDoomscrollBinding.inflate(layoutInflater); setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        immersive()
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val top = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
            if (resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE && top > 0) savedPortraitTopInset = top
            applyTopBarPadding(); insets
        }
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        paths = intent.getStringArrayListExtra("paths") ?: emptyList()
        val d = resources.displayMetrics.density
        b.pager.layoutManager = object : LinearLayoutManager(this) {
            override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
                val h = if (b.pager.height > 0) b.pager.height else resources.displayMetrics.heightPixels
                if (maxSlots == 1) { extraLayoutSpace[0] = 0; extraLayoutSpace[1] = 0 } else { extraLayoutSpace[0] = h; extraLayoutSpace[1] = h }
            }
        }; b.pager.setItemViewCacheSize(if (android.os.Build.VERSION.SDK_INT <= 27) 1 else 2)
        b.pager.adapter = object : RecyclerView.Adapter<Holder>() {
            override fun onCreateViewHolder(p: ViewGroup, t: Int): Holder {
                val vb = ItemDoomscrollVideoBinding.inflate(layoutInflater, p, false)
                vb.root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, p.height)
                return Holder(vb)
            }
            override fun getItemCount() = paths.size
            override fun onBindViewHolder(h: Holder, i: Int) {
                h.vb.texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, ht: Int) {
                        if (textures[i] != st) { surfaces.remove(i)?.release() }
                        val surface = if (textures[i] == st && surfaces[i]?.isValid == true) surfaces[i]!! else Surface(st)
                        textures[i] = st; surfaces[i] = surface
                        if (maxSlots == 1 && i != current) return
                        if (attachFor(i, surface, w, ht)) load(i, i == current)
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, ht: Int) {
                        if (slotOwner[i % maxSlots] == i) pool[i % maxSlots]?.setPropertyString("android-surface-size", "${w}x$ht")
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        detachIfOwner(i)
                        surfaces.remove(i)?.release(); textures.remove(i); return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) { if (i == current) lastFrameUpdateMs = System.currentTimeMillis() }
                }
                if (h.vb.texture.isAvailable && !(maxSlots == 1 && i != current)) {
                    val st = h.vb.texture.surfaceTexture!!
                    if (textures[i] != st) surfaces.remove(i)?.release()
                    val surface = if (textures[i] == st && surfaces[i]?.isValid == true) surfaces[i]!! else Surface(st)
                    textures[i] = st; surfaces[i] = surface
                    if (attachFor(i, surface, h.vb.texture.width, h.vb.texture.height)) load(i, i == current)
                }
            }
            override fun onViewRecycled(h: Holder) {
                val i = h.bindingAdapterPosition
                if (i >= 0) detachIfOwner(i)
            }
        }
        val snap = PagerSnapHelper(); snap.attachToRecyclerView(b.pager)
        b.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    val lm = rv.layoutManager as LinearLayoutManager
                    val pos = lm.findFirstCompletelyVisibleItemPosition()
                    if (pos >= 0 && pos != current) activate(pos)
                }
            }
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                for (pos in lm.findFirstVisibleItemPosition()..lm.findLastVisibleItemPosition()) {
                    val child = lm.findViewByPosition(pos) ?: continue
                    val visible = minOf(child.bottom, rv.height) - maxOf(child.top, 0)
                    if (visible > 0.55f * rv.height && pos != current && kotlin.math.abs(pos - current) == 1) activate(pos)
                }
            }
        })
        b.btnBack.setOnClickListener { finish() }
        b.btnPlayPause.setOnClickListener {
            val mpv = pool[current % maxSlots]; val paused = mpv?.getPropertyBoolean("pause") ?: false
            userPaused = !paused
            mpv?.setPropertyBoolean("pause", !paused)
            b.btnPlayPause.setImageResource(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
        }
        b.btnPrevVideo.setOnClickListener { go(current - 1) }
        b.btnNextVideo.setOnClickListener { go(current + 1) }
        b.btnMute.setOnClickListener {
            muted = !muted
            pool.values.forEach { it.setPropertyString("mute", if (muted) "yes" else "no"); it.setPropertyDouble("volume", 100.0) }
        }
        b.seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) { val dur = pool[current % maxSlots]?.getPropertyDouble("duration") ?: 0.0; pool[current % maxSlots]?.setPropertyDouble("time-pos", dur * p / 1000) }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        if (paths.isNotEmpty()) b.title.text = File(paths[0]).nameWithoutExtension
        handler.post(progress)
    }
    private fun immersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            else show(WindowInsetsCompat.Type.statusBars())
        }
        applyTopBarPadding()
    }
    private fun applyTopBarPadding() {
        val d = resources.displayMetrics.density
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val stableTop = androidx.core.view.ViewCompat.getRootWindowInsets(b.root)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: 0
        if (!land && savedPortraitTopInset == 0 && stableTop > 0) savedPortraitTopInset = stableTop
        val topPad = if (land) (8*d).toInt() else (if (savedPortraitTopInset > 0) savedPortraitTopInset else (24*d).toInt()) + (12*d).toInt()
        b.header.setPadding((8*d).toInt(), topPad, (8*d).toInt(), 0)
    }
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c); immersive()
    }
    override fun onResume() {
        super.onResume(); immersive()
        handler.removeCallbacks(progress); handler.post(progress)
        if (!userPaused && paths.isNotEmpty()) pool[current % maxSlots]?.setPropertyBoolean("pause", false)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) { immersive(); b.root.post { immersive() } } }
    private fun playerFor(i: Int): MPVLib = pool.getOrPut(i % maxSlots) {
        MPVLib.create(this)!!.apply {
            setOptionString("ao","audiotrack,opensles"); setOptionString("vo","gpu"); setOptionString("gpu-context","android")
            setOptionString("hwdec","mediacodec"); setOptionString("loop-file","inf")
            setOptionString("vd-lavc-fast","yes"); setOptionString("cache","no"); setOptionString("demuxer-readahead-secs","1"); setOptionString("demuxer-max-bytes","8MiB"); setOptionString("demuxer-max-back-bytes","4MiB")
            setOptionString("hr-seek","no"); setOptionString("hr-seek-framedrop","yes")
            setOptionString("demuxer-lavf-probesize","65536"); setOptionString("demuxer-lavf-analyzeduration","0.5")
            setOptionString("audio-buffer", if (Build.VERSION.SDK_INT <= 27) "0.25" else "0.1"); setOptionString("video-sync","audio")
            setOptionString("scale","bilinear"); setOptionString("dscale","bilinear"); setOptionString("cscale","bilinear")
            setOptionString("correct-downscaling","no"); setOptionString("linear-downscaling","no")
            setOptionString("sigmoid-upscaling","no"); setOptionString("deband","no"); setOptionString("interpolation","no")
            setOptionString("keep-open","yes"); setOptionString("sid","no"); init()
        }
    }
    private fun load(i: Int, play: Boolean) = synchronized(slotLock) { loadLocked(i, play) }
    private fun loadLocked(i: Int, play: Boolean) {
        // Jangan pernah loadfile ke slot milik posisi lain (fling jauh).
        if (slotOwner[i % maxSlots] != i) return
        val mpv = playerFor(i)
        if (loadedPaths[i % maxSlots] != paths[i]) {
            // Preload: pause SEBELUM loadfile agar mpv menahan frame pertama
            // dalam keadaan siap tampil, bukan memutar lalu di-pause.
            if (!play) mpv.setPropertyBoolean("pause", true)
            mpv.command(arrayOf("loadfile", paths[i], "replace")); loadedPaths[i % maxSlots] = paths[i]
        }
        mpv.setPropertyString("mute", if (muted) "yes" else "no"); mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyBoolean("pause", !play)
    }
    private fun activate(pos: Int) = synchronized(slotLock) { activateLocked(pos) }
    private fun activateLocked(pos: Int) {
        val prev = current
        if (maxSlots > 1 && prev != pos && slotOwner[prev % maxSlots] == prev) {
            pool[prev % maxSlots]?.setPropertyBoolean("pause", true)
            pool[prev % maxSlots]?.setPropertyString("mute", "yes")
            // Reset prev ke 0 ditunda + di executor (perilaku 'instant
            // transition' f5851d4): seek sinkron di sini mem-flush decoder
            // tepat saat video baru mulai, terasa sebagai jeda. Guard agar
            // tidak men-seek file baru bila slot sudah dipakai ulang.
            val old = pool[prev % maxSlots]; val oldPath = paths.getOrNull(prev)
            handler.postDelayed({ mpvExec.execute {
                synchronized(slotLock) {
                    if (slotOwner[prev % maxSlots] == prev && loadedPaths[prev % maxSlots] == oldPath)
                        old?.command(arrayOf("seek", "0", "absolute+keyframes"))
                }
            } }, 250)
        }
        current = pos; lastFrameUpdateMs = 0L
        b.title.text = File(paths[current]).nameWithoutExtension
        // Sudah ter-preload (slot milik pos + file sama): cukup unpause di
        // bawah, jangan attachSurface/load ulang — itu me-reconfigure vo.
        val alreadyReady = slotOwner[pos % maxSlots] == pos && loadedPaths[pos % maxSlots] == paths[pos]
        if (!alreadyReady) {
            val tv = (b.pager.findViewHolderForAdapterPosition(pos) as? Holder)?.vb?.texture
            if (surfaces[pos]?.isValid == true) {
                if (attachFor(pos, surfaces[pos]!!, tv?.width ?: 0, tv?.height ?: 0)) load(pos, true)
            } else if (tv?.isAvailable == true) {
                val st = tv.surfaceTexture!!
                textures[pos] = st; surfaces[pos] = Surface(st)
                if (attachFor(pos, surfaces[pos]!!, tv.width, tv.height)) load(pos, true)
            }
        }
        // Map surface/texture jangan tumbuh tanpa batas saat scroll panjang.
        surfaces.keys.filter { kotlin.math.abs(it - pos) > 2 && slotOwner[it % maxSlots] != it }
            .forEach { surfaces.remove(it)?.release(); textures.remove(it) }
        val mpv = playerFor(current)
        mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyString("mute", if (muted) "yes" else "no")
        userPaused = false; mpv.setPropertyBoolean("pause", false); b.seek.progress = 0
        b.time.text = "00:00 / " + fmt(durations[current] ?: 0.0)
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
        // Pastikan tetangga ter-preload walau bind-nya tadi ditolak saat
        // fling jauh (onBind tidak terpicu ulang saat mendekat).
        handler.post { synchronized(slotLock) {
            for (n in intArrayOf(pos - 1, pos + 1)) {
                if (n !in paths.indices || maxSlots == 1) continue
                if (slotOwner[n % maxSlots] == n && loadedPaths[n % maxSlots] == paths[n]) continue
                val tv = (b.pager.findViewHolderForAdapterPosition(n) as? Holder)?.vb?.texture
                val surf = surfaces[n]?.takeIf { it.isValid }
                    ?: tv?.takeIf { it.isAvailable }?.let { val st = it.surfaceTexture!!; textures[n] = st; Surface(st).also { sf -> surfaces[n] = sf } }
                if (surf != null && attachFor(n, surf, tv?.width ?: 0, tv?.height ?: 0)) loadLocked(n, false)
            }
        } }
    }
    private fun go(pos: Int) { if (pos in paths.indices) b.pager.smoothScrollToPosition(pos) }
    private fun fmt(sec: Double): String { val s = sec.toLong(); return "%02d:%02d".format(s/60,s%60) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(progress); pool.values.forEach { it.setPropertyBoolean("pause", true) } }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null); mpvExec.shutdownNow()
        pool.values.forEach { it.detachSurface(); it.destroy() }; pool.clear(); loadedPaths.clear(); textures.clear()
        surfaces.values.forEach { it.release() }; surfaces.clear()
        super.onDestroy()
    }
}

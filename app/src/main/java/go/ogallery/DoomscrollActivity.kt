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
    private val prefs by lazy { Prefs(this) }
    private var savedPortraitTopInset = 0
    private val pool = mutableMapOf<Int, MPVLib>()
    private val surfaces = mutableMapOf<Int, Surface>()
    private var lastFrameUpdateMs = 0L
    private var lastRecoverMs = 0L
    private val maxSlots = if (android.os.Build.VERSION.SDK_INT <= 27) 2 else 3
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
        if (mpv?.getPropertyBoolean("pause") == false && pos > 0.5 && lastFrameUpdateMs > 0 && nowMs - lastFrameUpdateMs > 700 && nowMs - lastRecoverMs > 1500) {
            lastRecoverMs = nowMs; val tv = (b.pager.findViewHolderForAdapterPosition(current) as? Holder)?.vb?.texture; mpvExec.execute { if (tv != null) mpv.setPropertyString("android-surface-size", "${tv.width}x${tv.height}"); mpv.command(arrayOf("seek","0","relative+exact")) }
        }
        handler.postDelayed(this, 500)
    } }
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
                extraLayoutSpace[0] = h; extraLayoutSpace[1] = h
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
                        if (textures[i] != st) { pool[i % maxSlots]?.detachSurface(); surfaces.remove(i)?.release() }
                        val surface = if (textures[i] == st && surfaces[i]?.isValid == true) surfaces[i]!! else Surface(st)
                        textures[i] = st; surfaces[i] = surface
                        playerFor(i).attachSurface(surface)
                        playerFor(i).setPropertyString("android-surface-size", "${w}x$ht")
                        val wasLoaded = loadedPaths[i % maxSlots] == paths[i]
                        load(i, i == current)
                        if (wasLoaded) playerFor(i).command(arrayOf("seek", "0", "relative+exact"))
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, ht: Int) {
                        pool[i % maxSlots]?.setPropertyString("android-surface-size", "${w}x$ht")
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        pool[i % maxSlots]?.setPropertyBoolean("pause", true); pool[i % maxSlots]?.detachSurface()
                        surfaces.remove(i)?.release(); textures.remove(i); return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) { if (i == current) lastFrameUpdateMs = System.currentTimeMillis() }
                }
                if (h.vb.texture.isAvailable) {
                    val surface = Surface(h.vb.texture.surfaceTexture); surfaces[i] = surface
                    playerFor(i).attachSurface(surface); load(i, i == current)
                }
            }
            override fun onViewRecycled(h: Holder) {
                val i = h.bindingAdapterPosition
                if (i >= 0) { pool[i % maxSlots]?.setPropertyBoolean("pause", true); pool[i % maxSlots]?.detachSurface() }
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
    override fun onResume() { super.onResume(); immersive(); handler.post(progress) }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) { immersive(); b.root.post { immersive() } } }
    private fun playerFor(i: Int): MPVLib = pool.getOrPut(i % maxSlots) {
        MPVLib.create(this)!!.apply {
            setOptionString("ao","audiotrack,opensles"); setOptionString("vo","gpu"); setOptionString("gpu-context","android")
            setOptionString("hwdec","mediacodec"); setOptionString("loop-file","inf")
            setOptionString("vd-lavc-fast","yes"); setOptionString("cache","no"); setOptionString("demuxer-readahead-secs","1"); setOptionString("demuxer-max-bytes","8MiB"); setOptionString("demuxer-max-back-bytes","4MiB")
            setOptionString("hr-seek","no"); setOptionString("hr-seek-framedrop","yes")
            setOptionString("demuxer-lavf-probesize","65536"); setOptionString("demuxer-lavf-analyzeduration","0.5")
            setOptionString("audio-buffer","0.1"); setOptionString("video-sync","audio")
            setOptionString("scale","bilinear"); setOptionString("dscale","bilinear"); setOptionString("cscale","bilinear")
            setOptionString("correct-downscaling","no"); setOptionString("linear-downscaling","no")
            setOptionString("sigmoid-upscaling","no"); setOptionString("deband","no"); setOptionString("interpolation","no")
            setOptionString("keep-open","yes"); setOptionString("sid","no"); init()
        }
    }
    private fun load(i: Int, play: Boolean) = synchronized(slotLock) { loadLocked(i, play) }
    private fun loadLocked(i: Int, play: Boolean) {
        val mpv = playerFor(i)

        if (loadedPaths[i % maxSlots] != paths[i]) { mpv.command(arrayOf("loadfile", paths[i], "replace")); loadedPaths[i % maxSlots] = paths[i] }
        mpv.setPropertyString("mute", if (muted) "yes" else "no"); mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyBoolean("pause", !play)
    }
    private fun activate(pos: Int) = synchronized(slotLock) { activateLocked(pos) }
    private fun activateLocked(pos: Int) {
        pool[current % maxSlots]?.setPropertyBoolean("pause", true); pool[current % maxSlots]?.setPropertyString("mute", "yes"); val old = pool[current % maxSlots]; handler.postDelayed({ mpvExec.execute { old?.command(arrayOf("seek", "0", "absolute+keyframes")) } }, 250)
        current = pos
        b.title.text = File(paths[current]).nameWithoutExtension
        val mpv = playerFor(current)
        mpv.setPropertyString("mute", if (muted) "yes" else "no"); mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyBoolean("pause", false); b.seek.progress = 0; b.time.text = "00:00 / " + fmt(durations[current] ?: 0.0)
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
        
    }
    private fun go(pos: Int) { if (pos in paths.indices) b.pager.smoothScrollToPosition(pos) }
    private fun fmt(sec: Double): String { val s = sec.toLong(); return "%02d:%02d".format(s/60,s%60) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(progress); pool.values.forEach { it.setPropertyBoolean("pause", true) } }
    override fun onDestroy() {
        handler.removeCallbacks(progress)
        pool.values.forEach { it.detachSurface(); it.destroy() }; pool.clear(); loadedPaths.clear(); textures.clear()
        surfaces.values.forEach { it.release() }; surfaces.clear(); mpvExec.shutdown()
        super.onDestroy()
    }
}

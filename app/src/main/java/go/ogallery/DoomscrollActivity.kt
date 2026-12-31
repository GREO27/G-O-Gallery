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
    private val loadedPaths = mutableMapOf<Int, String>()
    private val textures = mutableMapOf<Int, SurfaceTexture>()
    private val handler = Handler(Looper.getMainLooper())
    private val progress = object : Runnable { override fun run() {
        val mpv = pool[current]
        val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0; val dur = mpv?.getPropertyDouble("duration") ?: 0.0
        if (dur > 0) b.seek.progress = (pos * 1000 / dur).toInt()
        b.time.text = fmt(pos) + " / " + fmt(dur); handler.postDelayed(this, 500)
    } }
    inner class Holder(val vb: ItemDoomscrollVideoBinding) : RecyclerView.ViewHolder(vb.root)
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); b = ActivityDoomscrollBinding.inflate(layoutInflater); setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        immersive()
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        paths = intent.getStringArrayListExtra("paths") ?: emptyList()
        val d = resources.displayMetrics.density
        b.header.setPadding((8*d).toInt(), (28*d).toInt(), (8*d).toInt(), 0)
        b.pager.layoutManager = object : LinearLayoutManager(this) {
            override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
                val h = if (b.pager.height > 0) b.pager.height else resources.displayMetrics.heightPixels
                extraLayoutSpace[0] = h; extraLayoutSpace[1] = h
            }
        }; b.pager.setItemViewCacheSize(3)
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
                        if (textures[i] != st) { pool[i]?.detachSurface(); surfaces.remove(i)?.release() }
                        val surface = if (textures[i] == st && surfaces[i]?.isValid == true) surfaces[i]!! else Surface(st)
                        textures[i] = st; surfaces[i] = surface
                        playerFor(i).attachSurface(surface)
                        playerFor(i).setPropertyString("android-surface-size", "${w}x$ht")
                        val wasLoaded = loadedPaths[i] == paths[i]
                        load(i, i == current)
                        if (wasLoaded) playerFor(i).command(arrayOf("seek", "0", "relative+exact"))
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, ht: Int) {
                        pool[i]?.setPropertyString("android-surface-size", "${w}x$ht")
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        pool[i]?.setPropertyBoolean("pause", true); pool[i]?.detachSurface()
                        surfaces.remove(i)?.release(); textures.remove(i); return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
                if (h.vb.texture.isAvailable) {
                    val surface = Surface(h.vb.texture.surfaceTexture); surfaces[i] = surface
                    playerFor(i).attachSurface(surface); load(i, i == current)
                }
            }
            override fun onViewRecycled(h: Holder) {
                val i = h.bindingAdapterPosition
                if (i >= 0) { pool[i]?.setPropertyBoolean("pause", true); pool[i]?.detachSurface() }
            }
        }
        val snap = PagerSnapHelper(); snap.attachToRecyclerView(b.pager)
        b.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) handler.postDelayed({
                    pool.keys.filter { kotlin.math.abs(it - current) > 1 }.forEach { pool.remove(it)?.destroy(); loadedPaths.remove(it) }
                }, 400)
            }
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                for (pos in lm.findFirstVisibleItemPosition()..lm.findLastVisibleItemPosition()) {
                    val child = lm.findViewByPosition(pos) ?: continue
                    val visible = minOf(child.bottom, rv.height) - maxOf(child.top, 0)
                    if (visible > 0.55f * rv.height && pos != current) activate(pos)
                }
            }
        })
        b.btnBack.setOnClickListener { finish() }
        b.btnPlayPause.setOnClickListener {
            val mpv = pool[current]; val paused = mpv?.getPropertyBoolean("pause") ?: false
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
                if (fromUser) { val dur = pool[current]?.getPropertyDouble("duration") ?: 0.0; pool[current]?.setPropertyDouble("time-pos", dur * p / 1000) }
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
            show(WindowInsetsCompat.Type.statusBars()); isAppearanceLightStatusBars = false
        }
        applyTopBarPadding(); applyCutoutMask(resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
    }
    private fun applyTopBarPadding() {
        val d = resources.displayMetrics.density
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val stableTop = androidx.core.view.ViewCompat.getRootWindowInsets(b.root)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: 0
        if (!land && savedPortraitTopInset == 0 && stableTop > 0) savedPortraitTopInset = stableTop
        val topPad = if (land) (8*d).toInt() else (if (savedPortraitTopInset > 0) savedPortraitTopInset else (36*d).toInt()) + (6*d).toInt()
        b.header.setPadding((8*d).toInt(), topPad, (8*d).toInt(), 0)
    }
    private fun applyCutoutMask(isLandscape: Boolean) {
        val hide = if (isLandscape) prefs.hideNotchLandscape else prefs.hideNotchPortrait
        if (!hide) { b.notchMask.visibility = View.GONE; return }
        val ins = androidx.core.view.ViewCompat.getRootWindowInsets(b.root)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.statusBars())
        val lp = b.notchMask.layoutParams as android.widget.FrameLayout.LayoutParams
        if (!isLandscape) {
            lp.width = -1; lp.height = maxOf(ins?.top ?: 0, (28 * resources.displayMetrics.density).toInt()); lp.gravity = Gravity.TOP
        } else {
            val left = ins?.left ?: 0; val right = ins?.right ?: 0
            lp.width = maxOf(left, right, (28 * resources.displayMetrics.density).toInt()); lp.height = -1
            lp.gravity = if (right > left) Gravity.END else Gravity.START
        }
        b.notchMask.layoutParams = lp; b.notchMask.visibility = View.VISIBLE
    }
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c); immersive()
    }
    override fun onResume() { super.onResume(); immersive(); handler.post(progress) }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) { immersive(); b.root.post { immersive() } } }
    private fun playerFor(i: Int): MPVLib = pool.getOrPut(i) {
        MPVLib.create(this)!!.apply {
            setOptionString("ao","audiotrack,opensles"); setOptionString("vo","gpu"); setOptionString("gpu-context","android")
            setOptionString("hwdec","mediacodec"); setOptionString("loop-file","inf")
            setOptionString("vd-lavc-fast","yes"); setOptionString("cache","no"); setOptionString("demuxer-readahead-secs","1")
            setOptionString("hr-seek","no"); setOptionString("hr-seek-framedrop","yes")
            setOptionString("demuxer-lavf-probesize","65536"); setOptionString("demuxer-lavf-analyzeduration","0.5")
            setOptionString("audio-buffer","0.1"); setOptionString("video-sync","audio")
            setOptionString("scale","bilinear"); setOptionString("dscale","bilinear"); setOptionString("cscale","bilinear")
            setOptionString("correct-downscaling","no"); setOptionString("linear-downscaling","no")
            setOptionString("sigmoid-upscaling","no"); setOptionString("deband","no"); setOptionString("interpolation","no")
            setOptionString("keep-open","yes"); setOptionString("sid","no"); init()
        }
    }
    private fun load(i: Int, play: Boolean) {
        val mpv = playerFor(i)
        if (loadedPaths[i] != paths[i]) { mpv.command(arrayOf("loadfile", paths[i], "replace")); loadedPaths[i] = paths[i] }
        mpv.setPropertyString("mute", if (muted) "yes" else "no"); mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyBoolean("pause", !play)
    }
    private fun activate(pos: Int) {
        pool[current]?.setPropertyBoolean("pause", true); pool[current]?.setPropertyString("mute", "yes")
        current = pos
        b.title.text = File(paths[current]).nameWithoutExtension
        val mpv = playerFor(current)
        mpv.setPropertyString("mute", if (muted) "yes" else "no"); mpv.setPropertyDouble("volume", 100.0)
        mpv.setPropertyBoolean("pause", false)
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
        
    }
    private fun go(pos: Int) { if (pos in paths.indices) b.pager.smoothScrollToPosition(pos) }
    private fun fmt(sec: Double): String { val s = sec.toLong(); return "%02d:%02d".format(s/60,s%60) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(progress); pool.values.forEach { it.setPropertyBoolean("pause", true) } }
    override fun onDestroy() {
        handler.removeCallbacks(progress)
        pool.values.forEach { it.detachSurface(); it.destroy() }; pool.clear(); loadedPaths.clear(); textures.clear()
        surfaces.values.forEach { it.release() }; surfaces.clear()
        super.onDestroy()
    }
}

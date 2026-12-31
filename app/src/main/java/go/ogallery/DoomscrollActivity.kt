package go.ogallery
import android.os.*
import android.view.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.*
import dev.jdtech.mpv.MPVLib
import go.ogallery.databinding.ActivityDoomscrollBinding
import java.io.File
class DoomscrollActivity : AppCompatActivity() {
    private lateinit var b: ActivityDoomscrollBinding
    private var mpv: MPVLib? = null
    private var paths: List<String> = emptyList()
    private var current = 0
    private var muted = false
    private val handler = Handler(Looper.getMainLooper())
    private val progress = object : Runnable { override fun run() {
        val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0; val dur = mpv?.getPropertyDouble("duration") ?: 0.0
        if (dur > 0) b.seek.progress = (pos * 1000 / dur).toInt()
        b.time.text = fmt(pos) + " / " + fmt(dur); handler.postDelayed(this, 500)
    } }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); b = ActivityDoomscrollBinding.inflate(layoutInflater); setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        paths = intent.getStringArrayListExtra("paths") ?: emptyList()
        val d = resources.displayMetrics.density
        b.header.setPadding((8*d).toInt(), (8*d).toInt(), (8*d).toInt(), 0)
        b.pager.layoutManager = LinearLayoutManager(this)
        b.pager.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(View(p.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, p.height)
            }) {}
            override fun getItemCount() = paths.size
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {}
        }
        val snap = PagerSnapHelper(); snap.attachToRecyclerView(b.pager)
        b.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val v = snap.findSnapView(rv.layoutManager) ?: return
                val pos = rv.getChildAdapterPosition(v)
                if (pos >= 0 && pos != current) { current = pos; loadCurrent() }
            }
        })
        b.btnBack.setOnClickListener { finish() }
        b.btnPlayPause.setOnClickListener {
            val paused = mpv?.getPropertyBoolean("pause") ?: false
            mpv?.setPropertyBoolean("pause", !paused)
            b.btnPlayPause.setImageResource(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
        }
        b.btnPrevVideo.setOnClickListener { go(current - 1) }
        b.btnNextVideo.setOnClickListener { go(current + 1) }
        b.btnMute.setOnClickListener { muted = !muted; mpv?.setPropertyString("mute", if (muted) "yes" else "no"); mpv?.setPropertyDouble("volume", 100.0) }
        b.seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) { val dur = mpv?.getPropertyDouble("duration") ?: 0.0; mpv?.setPropertyDouble("time-pos", dur * p / 1000) }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        mpv = MPVLib.create(this)
        mpv?.apply {
            setOptionString("ao","audiotrack,opensles"); setOptionString("vo","gpu"); setOptionString("gpu-context","android")
            setOptionString("hwdec","mediacodec-copy"); setOptionString("loop-file","inf")
            setOptionString("sid","no"); init()
        }
        b.mpvSurface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) { mpv?.attachSurface(h.surface); loadCurrent() }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) { mpv?.setPropertyString("android-surface-size","${w}x$ht") }
            override fun surfaceDestroyed(h: SurfaceHolder) { mpv?.detachSurface() }
        })
        handler.post(progress)
    }
    private fun go(pos: Int) { if (pos in paths.indices) { current = pos; b.pager.smoothScrollToPosition(pos); loadCurrent() } }
    private fun loadCurrent() {
        if (paths.isEmpty()) return
        b.title.text = File(paths[current]).nameWithoutExtension
        mpv?.command(arrayOf("loadfile", paths[current], "replace"))
        if (b.mpvSurface.height > 0) { b.mpvSurface.translationY = b.mpvSurface.height.toFloat(); b.mpvSurface.animate().translationY(0f).setDuration(220).start() }
        mpv?.setPropertyString("mute", if (muted) "yes" else "no"); mpv?.setPropertyDouble("volume", 100.0); mpv?.setPropertyBoolean("pause", false)
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
    }
    private fun fmt(sec: Double): String { val s = sec.toLong(); return "%02d:%02d".format(s/60,s%60) }
    override fun onPause() { super.onPause(); mpv?.setPropertyBoolean("pause", true) }
    override fun onDestroy() { handler.removeCallbacks(progress); mpv?.destroy(); mpv = null; super.onDestroy() }
}

package go.ogallery

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import go.ogallery.databinding.ActivityDoomscrollBinding
import go.ogallery.databinding.ItemDoomscrollVideoBinding
import java.io.File

class DoomscrollActivity : AppCompatActivity() {
    private lateinit var b: ActivityDoomscrollBinding
    private var paths: List<String> = emptyList()
    private val pool = mutableMapOf<Int, ExoPlayer>()
    private var muted = false
    private var currentPos = 0
    private val handler = Handler(Looper.getMainLooper())

    private val player: ExoPlayer? get() = pool[currentPos]

    private val progressRunnable = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && p.duration > 0) {
                if (!b.seek.isPressed) {
                    b.seek.progress = (p.currentPosition * 1000 / p.duration).toInt().coerceIn(0, 1000)
                }
                b.time.text = fmt(p.currentPosition) + " / " + fmt(p.duration)
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        b = ActivityDoomscrollBinding.inflate(layoutInflater)
        setContentView(b.root)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            (b.header.layoutParams as android.widget.FrameLayout.LayoutParams).topMargin = bars.top
            b.header.requestLayout()
            insets
        }
        paths = intent.getStringArrayListExtra("paths") ?: emptyList()
        val layoutManager = LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false)
        b.pager.layoutManager = layoutManager
        b.pager.adapter = VideoAdapter()
        PagerSnapHelper().attachToRecyclerView(b.pager)
        b.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (recyclerView.height == 0) return
                for (i in 0 until recyclerView.childCount) {
                    val child = recyclerView.getChildAt(i)
                    val pos = recyclerView.getChildAdapterPosition(child)
                    if (pos < 0 || pos == currentPos) continue
                    val visibleTop = maxOf(child.top, 0)
                    val visibleBottom = minOf(child.bottom, recyclerView.height)
                    val visibleHeight = visibleBottom - visibleTop
                    if (visibleHeight > 0.55f * recyclerView.height) {
                        playAt(pos)
                        break
                    }
                }
            }
        })
        b.btnBack.setOnClickListener { finish() }
        b.btnPlayPause.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.isPlaying) p.pause() else p.play()
            b.btnPlayPause.setImageResource(if (p.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        }
        b.btnPrevVideo.setOnClickListener {
            if (currentPos > 0) b.pager.smoothScrollToPosition(currentPos - 1)
        }
        b.btnNextVideo.setOnClickListener {
            if (currentPos < paths.size - 1) b.pager.smoothScrollToPosition(currentPos + 1)
        }
        b.btnMute.setOnClickListener {
            muted = !muted
            pool.values.forEach { it.volume = if (muted) 0f else 1f }
            b.btnMute.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume)
        }
        b.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val p = player ?: return
                if (fromUser && p.duration > 0) p.seekTo(p.duration * progress / 1000)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        if (paths.isNotEmpty()) b.pager.post { playAt(0) }
        handler.post(progressRunnable)
    }

    private fun makePlayer(): ExoPlayer {
        val dataSources = androidx.media3.datasource.DefaultDataSource.Factory(this)
        val sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            this, io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegSubtitleExtractorsFactory()
        ).setDataSourceFactory(dataSources)
        val created = ExoPlayer.Builder(this)
            .setRenderersFactory(SubtitleSupport.renderersFactory(this, "hw+") { 0 })
            .setMediaSourceFactory(sources)
            .build()
        created.repeatMode = Player.REPEAT_MODE_ONE
        created.volume = if (muted) 0f else 1f
        created.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (created == player) {
                    b.btnPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                }
            }
        })
        return created
    }

    private fun ensurePool(center: Int) {
        val wanted = (center - 1..center + 1).filter { it in paths.indices }.toSet()
        val remove = pool.keys.filter { it !in wanted }
        remove.forEach { pos ->
            (b.pager.findViewHolderForAdapterPosition(pos) as? VideoAdapter.H)?.bind?.playerView?.player = null
            pool.remove(pos)?.release()
        }
        wanted.forEach { pos ->
            if (!pool.containsKey(pos)) {
                val created = makePlayer()
                created.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(paths[pos]))))
                created.repeatMode = Player.REPEAT_MODE_ONE
                created.playWhenReady = false
                created.prepare()
                pool[pos] = created
            }
            val holder = b.pager.findViewHolderForAdapterPosition(pos) as? VideoAdapter.H
            if (holder != null && holder.bind.playerView.player != pool[pos]) {
                holder.bind.playerView.player = pool[pos]
            }
        }
    }

    private fun playAt(pos: Int) {
        if (pos !in paths.indices) return
        pool[currentPos]?.pause()
        currentPos = pos
        ensurePool(pos)
        b.title.text = File(paths[pos]).name.substringBeforeLast('.')
        b.seek.progress = 0
        b.time.text = "00:00 / 00:00"
        pool[pos]?.volume = if (muted) 0f else 1f
        pool[pos]?.play()
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
    }

    private fun fmt(ms: Long): String {
        val sec = ms / 1000
        return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60)
        else "%02d:%02d".format(sec / 60, sec % 60)
    }

    override fun onPause() {
        super.onPause()
        pool.values.forEach { it.pause() }
        b.btnPlayPause.setImageResource(R.drawable.ic_play)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pool.values.forEach { it.release() }
        pool.clear()
        super.onDestroy()
    }

    inner class VideoAdapter : RecyclerView.Adapter<VideoAdapter.H>() {
        inner class H(val bind: ItemDoomscrollVideoBinding) : RecyclerView.ViewHolder(bind.root)
        override fun onCreateViewHolder(p: ViewGroup, t: Int): H =
            H(ItemDoomscrollVideoBinding.inflate(layoutInflater, p, false))
        override fun getItemCount() = paths.size
        override fun onBindViewHolder(h: H, i: Int) {
            h.bind.playerView.player = pool[i]
            if (kotlin.math.abs(i - currentPos) <= 1) {
                h.bind.playerView.post { ensurePool(currentPos) }
            }
        }
        override fun onViewRecycled(h: H) {
            h.bind.playerView.player = null
            super.onViewRecycled(h)
        }
    }
}

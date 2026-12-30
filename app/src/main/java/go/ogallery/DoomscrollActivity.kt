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
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import go.ogallery.databinding.ActivityDoomscrollBinding
import go.ogallery.databinding.ItemDoomscrollVideoBinding
import java.io.File

class DoomscrollActivity : AppCompatActivity() {
    private lateinit var b: ActivityDoomscrollBinding
    private var paths: List<String> = emptyList()
    private var player: ExoPlayer? = null
    private var preloadPlayer: ExoPlayer? = null
    private var preloadPos = -1
    private var muted = false
    private var currentPos = 0
    private var attachedView: PlayerView? = null
    private var attachedThumb: android.widget.ImageView? = null
    private val thumbPool = java.util.concurrent.Executors.newFixedThreadPool(2)
    private val thumbCache = mutableMapOf<String, android.graphics.Bitmap>()
    private val handler = Handler(Looper.getMainLooper())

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
        val snapHelper = PagerSnapHelper()
        snapHelper.attachToRecyclerView(b.pager)
        b.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val snapView = snapHelper.findSnapView(layoutManager) ?: return
                val newPos = recyclerView.getChildAdapterPosition(snapView)
                if (newPos >= 0 && newPos != currentPos) playAt(newPos)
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
            val p = player ?: return@setOnClickListener
            muted = !muted
            p.volume = if (muted) 0f else 1f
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
        createPlayer()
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
        created.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (created == player) attachedThumb?.visibility = android.view.View.GONE
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (created == player) {
                    b.btnPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                }
            }
        })
        return created
    }

    private fun createPlayer() {
        player = makePlayer()
    }

    private fun preloadNext(pos: Int) {
        if (pos !in paths.indices || preloadPos == pos) return
        preloadPlayer?.release()
        preloadPlayer = makePlayer()
        preloadPos = pos
        preloadPlayer?.volume = 0f
        preloadPlayer?.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(paths[pos]))))
        preloadPlayer?.repeatMode = Player.REPEAT_MODE_ONE
        preloadPlayer?.prepare()
        preloadPlayer?.pause()
    }

    private fun playAt(pos: Int) {
        if (pos !in paths.indices) return
        currentPos = pos
        val holder = b.pager.findViewHolderForAdapterPosition(pos) as? VideoAdapter.H ?: return
        val usePreloaded = preloadPlayer != null && preloadPos == pos
        attachedThumb?.visibility = android.view.View.VISIBLE
        player?.pause()
        attachedView?.player = null
        if (usePreloaded) {
            val old = player
            player = preloadPlayer
            preloadPlayer = null
            preloadPos = -1
            old?.release()
        } else {
            preloadPlayer?.release()
            preloadPlayer = null
            preloadPos = -1
        }
        attachedView = holder.bind.playerView
        attachedThumb = holder.bind.thumb
        attachedThumb?.visibility = android.view.View.VISIBLE
        holder.bind.playerView.visibility = android.view.View.VISIBLE
        holder.bind.playerView.player = player
        b.title.text = File(paths[pos]).name.substringBeforeLast('.')
        b.seek.progress = 0
        b.time.text = "00:00 / 00:00"
        player?.volume = if (muted) 0f else 1f
        if (usePreloaded) {
            player?.seekTo(0)
        } else {
            player?.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(paths[pos]))))
            player?.repeatMode = Player.REPEAT_MODE_ONE
            player?.prepare()
        }
        player?.play()
        preloadNext(pos + 1)
        b.btnPlayPause.setImageResource(R.drawable.ic_pause)
    }

    private fun loadThumb(path: String, iv: android.widget.ImageView) {
        iv.tag = path
        iv.visibility = android.view.View.VISIBLE
        thumbCache[path]?.let { iv.setImageBitmap(it); return }
        iv.setImageBitmap(null)
        thumbPool.execute {
            val bmp = try {
                val r = android.media.MediaMetadataRetriever()
                r.setDataSource(path)
                val frame = r.getFrameAtTime(1000000)
                r.release()
                frame?.let { android.graphics.Bitmap.createScaledBitmap(it, 360, 640, true) }
            } catch (_: Exception) { null }
            if (bmp != null) {
                synchronized(thumbCache) { thumbCache[path] = bmp }
                runOnUiThread { if (iv.tag == path) iv.setImageBitmap(bmp) }
            }
        }
    }

    private fun fmt(ms: Long): String {
        val sec = ms / 1000
        return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60)
        else "%02d:%02d".format(sec / 60, sec % 60)
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
        b.btnPlayPause.setImageResource(R.drawable.ic_play)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        attachedView?.player = null
        player?.release()
        player = null
        preloadPlayer?.release()
        preloadPlayer = null
        super.onDestroy()
    }

    inner class VideoAdapter : RecyclerView.Adapter<VideoAdapter.H>() {
        inner class H(val bind: ItemDoomscrollVideoBinding) : RecyclerView.ViewHolder(bind.root)
        override fun onCreateViewHolder(p: ViewGroup, t: Int): H =
            H(ItemDoomscrollVideoBinding.inflate(layoutInflater, p, false))
        override fun getItemCount() = paths.size
        override fun onBindViewHolder(h: H, i: Int) {
            loadThumb(paths[i], h.bind.thumb)
            if (i != currentPos && h.bind.playerView == attachedView) {
                h.bind.playerView.player = null
                attachedView = null
            }
        }
        override fun onViewRecycled(h: H) {
            if (h.bind.playerView == attachedView) {
                h.bind.playerView.player = null
                attachedView = null
            }
            super.onViewRecycled(h)
        }
    }
}

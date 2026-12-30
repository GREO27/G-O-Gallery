package go.ogallery
import android.content.Intent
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
import go.ogallery.databinding.ActivityPlayerBinding
import java.io.File
class PlayerActivity : AppCompatActivity(), MPVLib.EventObserver {
    private lateinit var b: ActivityPlayerBinding
    private lateinit var prefs: Prefs
    private var mpv: MPVLib? = null
    private var paths: List<String> = emptyList()
    private var index = 0
    private var barsVisible = true
    private var subEnabled = false
    private var lastSid = 1
    private var repeatMode = 0
    private var speed = 1f
    private var aspectMode = 0
    private var decoderMode: String? = null
    private var externalSub: String? = null
    private var fontPath: String? = null
    private var muted = false
    private var slideshow: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val progress = object : Runnable {
        override fun run() {
            val pos = mpv?.getPropertyDouble("time-pos") ?: 0.0
            val dur = mpv?.getPropertyDouble("duration") ?: 0.0
            if (dur > 0) { b.seek.valueTo = dur.toFloat().coerceAtLeast(1f); b.seek.value = pos.toFloat().coerceIn(0f, b.seek.valueTo) }
            b.time.text = fmt((pos * 1000).toLong()); b.duration.text = fmt((dur * 1000).toLong())
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        prefs = Prefs(this); b = ActivityPlayerBinding.inflate(layoutInflater); setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        paths = intent.getStringArrayListExtra("paths") ?: listOfNotNull(intent.data?.path)
        index = intent.getIntExtra("index", 0).coerceIn(0, (paths.size - 1).coerceAtLeast(0))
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
        b.mpvSurface.setOnClickListener { toggleBars() }
        b.seek.addOnChangeListener { _, v, fromUser -> if (fromUser) mpv?.setPropertyDouble("time-pos", v.toDouble()) }
        b.seek.setLabelFormatter { fmt(it.toLong() * 1000) }
        initMpv(); handler.post(progress)
    }
    private fun initMpv() {
        mpv = MPVLib.create(this)
        mpv?.apply {
            setOptionString("vo", "gpu"); setOptionString("gpu-context", "android")
            setOptionString("hwdec", hwdec()); setOptionString("sub-auto", "fuzzy")
            setOptionString("embeddedfonts", "yes"); setOptionString("sub-ass-override", "no")
            setOptionString("sid", "no"); setOptionString("keep-open", "yes")
            init(); addObserver(this@PlayerActivity)
        }
        b.mpvSurface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) { mpv?.attachSurface(h.surface); loadCurrent() }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) { mpv?.setPropertyString("android-surface-size", "${w}x$ht") }
            override fun surfaceDestroyed(h: SurfaceHolder) { mpv?.detachSurface() }
        })
    }
    private fun hwdec() = when (decoderMode ?: prefs.defaultDecoder) { "hw" -> "mediacodec"; "sw" -> "no"; else -> "mediacodec-copy" }
    private fun loadCurrent() {
        if (paths.isEmpty()) return
        val path = paths[index]; b.title.text = File(path).name
        mpv?.setPropertyString("hwdec", hwdec())
        mpv?.command(arrayOf("loadfile", path, "replace"))
        externalSub?.let { mpv?.command(arrayOf("sub-add", it, "select")) }
        mpv?.setPropertyString("sid", if (subEnabled) lastSid.toString() else "no")
        mpv?.setPropertyBoolean("pause", false); b.btnPlay.setImageResource(R.drawable.ic_pause)
        applyRepeat(); applySubStyle()
    }
    private fun togglePlay() {
        val paused = mpv?.getPropertyBoolean("pause") ?: false
        mpv?.setPropertyBoolean("pause", !paused)
        b.btnPlay.setImageResource(if (paused) R.drawable.ic_pause else R.drawable.ic_play)
    }
    private fun move(d: Int) { val n = index + d; if (n in paths.indices) { index = n; loadCurrent() } }
    private fun cycleRepeat() { repeatMode = (repeatMode + 1) % 4; applyRepeat(); toast(arrayOf("Repeat off","Repeat one","Repeat all","Shuffle")[repeatMode]) }
    private fun applyRepeat() {
        mpv?.setPropertyString("loop-file", if (repeatMode == 1) "inf" else "no")
        b.btnInfo.setImageResource(when (repeatMode) { 1 -> R.drawable.ic_repeat_one; 2 -> R.drawable.ic_repeat_all; 3 -> R.drawable.ic_shuffle; else -> R.drawable.ic_repeat })
        b.btnInfo.alpha = if (repeatMode == 0) 0.5f else 1f
    }
    private fun toggleSub() {
        subEnabled = !subEnabled; b.btnHide.alpha = if (subEnabled) 1f else 0.5f
        mpv?.setPropertyString("sid", if (subEnabled) lastSid.toString() else "no")
        toast(if (subEnabled) "Subtitle on" else "Subtitle off")
    }
    private fun showSubtitleMenu() {
        MaterialAlertDialogBuilder(this).setTitle("Subtitle")
            .setItems(arrayOf("Pilih trek subtitle", "File subtitle", "Atur subtitle")) { _, i ->
                when (i) { 0 -> showTrackPicker(); 1 -> pickFile(4101); else -> showSubtitleCustomize() }
            }.show()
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
        externalSub?.let { labels.add(File(it).name); ids.add(-2); codecs.add(File(it).extension) }
        MaterialAlertDialogBuilder(this).setTitle("Pilih trek subtitle")
            .setSingleChoiceItems(labels.toTypedArray(), if (!subEnabled) 0 else ids.indexOf(lastSid).coerceAtLeast(0)) { d, i ->
                when (ids[i]) {
                    -1 -> { subEnabled = false; mpv?.setPropertyString("sid", "no") }
                    -2 -> { subEnabled = true; externalSub?.let { mpv?.command(arrayOf("sub-add", it, "select")) } }
                    else -> { subEnabled = true; lastSid = ids[i]; mpv?.setPropertyInt("sid", ids[i]); applySubStyle(codecs[i]) }
                }
                b.btnHide.alpha = if (subEnabled) 1f else 0.5f; d.dismiss()
            }.show()
    }
    private fun applySubStyle(codec: String = "") {
        val rich = codec.lowercase() in listOf("ass","ssa","ttml","xml") || externalSub?.let { File(it).extension.lowercase() in listOf("ass","ssa","ttml","xml") } == true
        mpv?.apply {
            if (rich) { setPropertyString("sub-ass-override", "no"); setPropertyString("embeddedfonts", "yes") }
            else {
                setPropertyString("sub-ass-override", "force")
                setPropertyDouble("sub-scale", prefs.subSize / 18.0)
                setPropertyInt("sub-pos", 100 - prefs.subBottom)
                setPropertyString("sub-bold", if (prefs.subBold) "yes" else "no")
                setPropertyDouble("sub-border-size", prefs.subOutlineSize.toDouble())
                setPropertyString("sub-color", arrayOf("#FFFFFF","#FFFF00","#00FFFF","#00FF00")[prefs.subColor])
                fontPath?.let { setPropertyString("sub-fonts-dir", File(it).parent ?: "") }
            }
        }
    }
    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        listOf("Rename","Speed","Aspect ratio","Change orientation","Slideshow","Decoder: ${decoderLabel()}").forEach { menu.menu.add(it) }
        menu.setOnMenuItemClickListener {
            when (it.title.toString().substringBefore(':')) {
                "Rename" -> rename(); "Speed" -> speedPicker(); "Aspect ratio" -> aspectPicker()
                "Change orientation" -> requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                "Slideshow" -> slideshowDialog(); "Decoder" -> decoderPicker()
            }; true
        }; menu.show()
    }
    private fun decoderLabel() = when (decoderMode ?: prefs.defaultDecoder) { "hw" -> "HW"; "sw" -> "SW"; else -> "HW+" }
    private fun decoderPicker() {
        val labels = arrayOf("HW (Hardware saja)","HW+ (Auto + fallback)","SW (Software)"); val values = arrayOf("hw","hw_plus","sw")
        MaterialAlertDialogBuilder(this).setTitle("Decoder").setSingleChoiceItems(labels, values.indexOf(decoderMode ?: prefs.defaultDecoder)) { d, i ->
            decoderMode = values[i]; mpv?.setPropertyString("hwdec", hwdec()); toast("Decoder: ${labels[i]}"); d.dismiss()
        }.show()
    }
    private fun speedPicker() {
        val values = floatArrayOf(0.5f,0.75f,1f,1.25f,1.5f,2f)
        MaterialAlertDialogBuilder(this).setTitle("Speed").setSingleChoiceItems(values.map { "${it}x" }.toTypedArray(), values.toList().indexOf(speed)) { d, i ->
            speed = values[i]; mpv?.setPropertyDouble("speed", speed.toDouble()); d.dismiss()
        }.show()
    }
    private fun aspectPicker() {
        MaterialAlertDialogBuilder(this).setTitle("Aspect ratio").setSingleChoiceItems(arrayOf("Fit","Fill","Zoom"), aspectMode) { d, i ->
            aspectMode = i; mpv?.setPropertyDouble("panscan", if (i == 0) 0.0 else 1.0); d.dismiss()
        }.show()
    }
    private fun rename() {
        val file = File(paths[index]); val input = EditText(this).apply { setText(file.nameWithoutExtension) }
        MaterialAlertDialogBuilder(this).setTitle("Rename").setView(input).setPositiveButton("OK") { _, _ ->
            val dest = File(file.parent, input.text.toString() + "." + file.extension)
            if (file.renameTo(dest)) { paths = paths.toMutableList().also { it[index] = dest.absolutePath }; b.title.text = dest.name; toast("Renamed") } else toast("Rename failed")
        }.setNegativeButton("Cancel", null).show()
    }
    private fun slideshowDialog() {
        MaterialAlertDialogBuilder(this).setTitle("Slideshow").setMessage("Mulai slideshow?").setPositiveButton("Mulai") { _, _ ->
            slideshow?.let { handler.removeCallbacks(it) }
            val r = object : Runnable { override fun run() { move(1); handler.postDelayed(this, 10000) } }
            slideshow = r; handler.postDelayed(r, 10000)
        }.setNegativeButton("Batal", null).show()
    }
    private fun showSubtitleCustomize() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,24,48,24) }
        fun slider(label: String, min: Int, max: Int, value: Int, set: (Int) -> Unit) {
            val tv = TextView(this).apply { text = "$label: $value" }; layout.addView(tv)
            layout.addView(SeekBar(this).apply { this.max = max - min; progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) { val v = p + min; tv.text = "$label: $v"; set(v); applySubStyle() }
                    override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {}
                }) })
        }
        layout.addView(Button(this).apply { text = "Custom font"; setOnClickListener { pickFile(4102) } })
        slider("Size",10,40,prefs.subSize){prefs.subSize=it}
        slider("Bottom distance (%)",0,40,prefs.subBottom){prefs.subBottom=it}
        slider("Bold size",0,3,prefs.subBoldSize){prefs.subBoldSize=it}
        slider("Outline size",0,10,prefs.subOutlineSize){prefs.subOutlineSize=it}
        slider("Background size",0,30,prefs.subBgSize){prefs.subBgSize=it}
        slider("Background opacity (%)",0,100,prefs.subBgOpacity){prefs.subBgOpacity=it}
        MaterialAlertDialogBuilder(this).setTitle("Atur subtitle").setView(ScrollView(this).apply{addView(layout)}).setPositiveButton("OK",null).show()
    }
    private fun pickFile(code: Int) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*" }, code) }
    @Deprecated("Deprecated") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req,res,data); if (res != RESULT_OK) return
        val uri = data?.data ?: return
        Thread { try {
            var name = "picked.srt"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
            val out = File(File(cacheDir,"subtitle").apply{mkdirs()}, name)
            contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
            runOnUiThread {
                if (req == 4101) { externalSub = out.absolutePath; subEnabled = true; mpv?.command(arrayOf("sub-add", out.absolutePath, "select")); toast("Subtitle: $name") }
                else { fontPath = out.absolutePath; applySubStyle() }
            }
        } catch (e: Exception) { runOnUiThread { toast("Failed: ${e.message}") } } }.start()
    }
    private fun toggleBars() {
        barsVisible = !barsVisible; val v = if (barsVisible) View.VISIBLE else View.GONE
        b.topBar.visibility = v; b.bottomBar.visibility = v
        b.scrimTopView.visibility = if (prefs.hideFade) View.GONE else v
        if (prefs.hideFade) b.bottomBar.background = null
    }
    private fun applyBars(c: Configuration) {
        val land = c.orientation == Configuration.ORIENTATION_LANDSCAPE; val d = resources.displayMetrics.density
        b.topBar.setPadding((8*d).toInt(), ((if(land)6 else 50)*d).toInt(), (8*d).toInt(), 0)
        b.bottomBar.setPadding(((if(land)4 else 16)*d).toInt(),0,((if(land)4 else 16)*d).toInt(),((if(land)4 else 16)*d).toInt())
    }
    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(b.bottomBar) { v, insets ->
            val nav = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            var bottom = nav.bottom
            if (Build.VERSION.SDK_INT < 30 && bottom == 0 && resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                val id = resources.getIdentifier("navigation_bar_height","dimen","android"); if (id > 0) bottom = resources.getDimensionPixelSize(id)
            }
            val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val base = ((if(land)4 else 16)*resources.displayMetrics.density).toInt()
            v.setPadding(v.paddingLeft,v.paddingTop,v.paddingRight,base + if(land)0 else bottom); insets
        }; ViewCompat.requestApplyInsets(b.root)
    }
    private fun applyImmersive() {
        if (!prefs.immersive) return
        @Suppress("DEPRECATION") window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars()); hide(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); applyBars(c); ViewCompat.requestApplyInsets(b.root); applyImmersive() }
    override fun onResume() { super.onResume(); applyImmersive() }
    override fun onPause() { super.onPause(); if (!prefs.backgroundPlay) mpv?.setPropertyBoolean("pause", true) }
    override fun onDestroy() { slideshow?.let{handler.removeCallbacks(it)}; handler.removeCallbacks(progress); mpv?.removeObserver(this); mpv?.destroy(); mpv=null; super.onDestroy() }
    override fun eventProperty(name: String) {}
    override fun eventProperty(name: String, value: Long) {}
    override fun eventProperty(name: String, value: Double) {}
    override fun eventProperty(name: String, value: Boolean) {}
    override fun eventProperty(name: String, value: String) {}
    override fun event(eventId: Int) { runOnUiThread { if (mpv?.getPropertyBoolean("eof-reached") == true) when(repeatMode){2->move(1);3->{index=paths.indices.random();loadCurrent()}} } }
    private fun toast(msg: String) { b.seekToast.text=msg; b.seekToast.visibility=View.VISIBLE; handler.postDelayed({b.seekToast.visibility=View.GONE},400) }
    private fun fmt(ms: Long): String { val s=ms/1000; return "%02d:%02d".format(s/60,s%60) }
}

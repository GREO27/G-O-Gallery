package go.ogallery

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.SubtitleDecoderFactory
import androidx.media3.extractor.text.SubtitleOutputBuffer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.SubtitleDecoder
import androidx.media3.extractor.text.SubtitleInputBuffer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FFmpegOnlyRenderersFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.File

object SubtitleSupport {
    val extensions = listOf("srt", "vtt", "ass", "ssa", "ttml", "xml", "pgs", "sup", "dvb", "sub")

    fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "xml" -> MimeTypes.APPLICATION_TTML
        "pgs", "sup" -> MimeTypes.APPLICATION_PGS
        "dvb" -> MimeTypes.APPLICATION_DVBSUBS
        "sub" -> MimeTypes.APPLICATION_VOBSUB
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    fun configuration(uri: Uri, ext: String): MediaItem.SubtitleConfiguration =
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mimeFor(ext))
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()

    /** Cari subtitle nama sama di folder yang sama, lalu varian bahasa, lalu folder Subtitles/Subs. */
    fun findSidecar(videoPath: String?): File? {
        if (videoPath.isNullOrEmpty()) return null
        val video = File(videoPath)
        val dir = video.parentFile ?: return null
        val base = video.nameWithoutExtension
        for (ext in extensions) {
            val f = File(dir, "$base.$ext")
            if (f.exists()) return f
        }
        val siblings = try { dir.listFiles() } catch (_: Exception) { null } ?: emptyArray()
        val lowerBase = base.lowercase()
        for (f in siblings) {
            val name = f.name.lowercase()
            if (name.startsWith("$lowerBase.") && extensions.any { name.endsWith(".$it") }) return f
        }
        for (sub in listOf("Subtitles", "subtitles", "Subs", "subs")) {
            val subDir = File(dir, sub)
            for (ext in extensions) {
                val f = File(subDir, "$base.$ext")
                if (f.exists()) return f
            }
        }
        return null
    }

    fun renderersFactory(context: Context, mode: String, offsetMs: () -> Int): DefaultRenderersFactory {
        val factory: DefaultRenderersFactory = when (mode) {
            "hw" -> DefaultRenderersFactory(context).apply {
                setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            }
            "sw" -> FFmpegOnlyRenderersFactory(context)
            else -> NextRenderersFactory(context).apply {
                setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            }
        }
        return if (offsetMs() == 0) factory else OffsetRenderersFactory(context, factory, offsetMs)
    }
}

class OffsetRenderersFactory(
    context: Context,
    private val delegate: DefaultRenderersFactory,
    private val offsetMs: () -> Int
) : DefaultRenderersFactory(context) {
    override fun createRenderers(
        eventHandler: android.os.Handler,
        videoRendererEventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
        audioRendererEventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: androidx.media3.exoplayer.metadata.MetadataOutput
    ): Array<Renderer> {
        val renderers = delegate.createRenderers(
            eventHandler, videoRendererEventListener, audioRendererEventListener,
            textRendererOutput, metadataRendererOutput
        )
        return renderers.map { renderer ->
            if (renderer is TextRenderer) {
                TextRenderer(textRendererOutput, eventHandler.looper, OffsetSubtitleDecoderFactory(offsetMs))
            } else renderer
        }.toTypedArray()
    }
}

class OffsetSubtitleDecoderFactory(private val offsetMs: () -> Int) : SubtitleDecoderFactory {
    override fun supportsFormat(format: androidx.media3.common.Format): Boolean =
        SubtitleDecoderFactory.DEFAULT.supportsFormat(format)

    override fun createDecoder(format: androidx.media3.common.Format): SubtitleDecoder =
        OffsetSubtitleDecoder(SubtitleDecoderFactory.DEFAULT.createDecoder(format), offsetMs)
}

class OffsetSubtitleDecoder(
    private val delegate: SubtitleDecoder,
    private val offsetMs: () -> Int
) : SubtitleDecoder {
    override fun getName(): String = delegate.name
    override fun dequeueInputBuffer(): SubtitleInputBuffer? = delegate.dequeueInputBuffer()
    override fun queueInputBuffer(inputBuffer: SubtitleInputBuffer) = delegate.queueInputBuffer(inputBuffer)
    override fun dequeueOutputBuffer(): SubtitleOutputBuffer? {
        val buffer = delegate.dequeueOutputBuffer() ?: return null
        val offsetUs = offsetMs() * 1000L
        if (offsetUs == 0L || buffer.isEndOfStream) return buffer
        return ShiftedBuffer(buffer, offsetUs)
    }
    override fun flush() = delegate.flush()
    override fun release() = delegate.release()
    override fun setOutputStartTimeUs(timeUs: Long) = delegate.setOutputStartTimeUs(timeUs)
    override fun setPositionUs(positionUs: Long) = delegate.setPositionUs(positionUs)
}

class ShiftedBuffer(
    private val original: SubtitleOutputBuffer,
    offsetUs: Long
) : SubtitleOutputBuffer() {
    init {
        setContent(original.timeUs + offsetUs, ShiftedSubtitle(original, offsetUs), 0L)
        skippedOutputBufferCount = original.skippedOutputBufferCount
        shouldBeSkipped = original.shouldBeSkipped
        if (original.isKeyFrame) addFlag(C.BUFFER_FLAG_KEY_FRAME)
        if (original.isFirstSample) addFlag(C.BUFFER_FLAG_FIRST_SAMPLE)
        if (original.isLastSample) addFlag(C.BUFFER_FLAG_LAST_SAMPLE)
        if (original.hasSupplementalData()) addFlag(C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA)
        if (original.notDependedOn()) addFlag(C.BUFFER_FLAG_NOT_DEPENDED_ON)
    }
    override fun release() {
        try { original.release() } catch (_: Exception) {}
    }
}

class ShiftedSubtitle(private val inner: Subtitle, private val offsetUs: Long) : Subtitle {
    override fun getNextEventTimeIndex(timeUs: Long): Int = inner.getNextEventTimeIndex(timeUs - offsetUs)
    override fun getEventTimeCount(): Int = inner.eventTimeCount
    override fun getEventTime(index: Int): Long = inner.getEventTime(index) + offsetUs
    override fun getCues(timeUs: Long): List<Cue> = try { inner.getCues(timeUs - offsetUs) } catch (_: Exception) { emptyList() }
}

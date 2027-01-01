package go.ogallery
import android.graphics.Bitmap
import android.util.LruCache
object ThumbCache {
    val memory: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    fun key(path: String, date: Long, size: Long) = "$path|$date|$size|320"
}

package go.ogallery
import android.content.Context
class Prefs(c: Context) {
    private val p = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    var viewList: Boolean get() = p.getBoolean("viewList", false); set(v) = p.edit().putBoolean("viewList", v).apply()
    var columns: Int get() = p.getInt("columns", 3); set(v) = p.edit().putInt("columns", v).apply()
    var sort: Int get() = p.getInt("sort", 0); set(v) = p.edit().putInt("sort", v).apply()
    var subSize: Int get() = p.getInt("subSize", 18); set(v) = p.edit().putInt("subSize", v).apply()
    var subBottom: Int get() = p.getInt("subBottom", 8); set(v) = p.edit().putInt("subBottom", v).apply()
    var subSync: Int get() = p.getInt("subSync", 0); set(v) = p.edit().putInt("subSync", v).apply()
    var subBgSize: Int get() = p.getInt("subBgSize", 8); set(v) = p.edit().putInt("subBgSize", v).apply()
    var subBgOpacity: Int get() = p.getInt("subBgOpacity", 50); set(v) = p.edit().putInt("subBgOpacity", v).apply()
    var subBold: Boolean get() = p.getBoolean("subBold", true); set(v) = p.edit().putBoolean("subBold", v).apply()
    var subColor: Int get() = p.getInt("subColor", 0); set(v) = p.edit().putInt("subColor", v).apply()
    var crashLog: Boolean get() = p.getBoolean("crashLog", true); set(v) = p.edit().putBoolean("crashLog", v).apply()
    var homeAll: Boolean get() = p.getBoolean("homeAll", false); set(v) = p.edit().putBoolean("homeAll", v).apply()
    var autoplay: Boolean get() = p.getBoolean("autoplay", true); set(v) = p.edit().putBoolean("autoplay", v).apply()
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()
    var subOutline: Boolean get() = p.getBoolean("subOutline", true); set(v) = p.edit().putBoolean("subOutline", v).apply()
    var tapSeconds: Int get() = p.getInt("tapSeconds", 10); set(v) = p.edit().putInt("tapSeconds", v).apply()
    var decoderMode: Int get() = p.getInt("decoderMode", 0); set(v) = p.edit().putInt("decoderMode", v).apply()
    var cache: String get() = p.getString("cache", "") ?: ""; set(v) = p.edit().putString("cache", v).apply()
}

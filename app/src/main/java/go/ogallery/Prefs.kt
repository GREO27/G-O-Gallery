package go.ogallery
import android.content.Context
class Prefs(c: Context) {
    private val p = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    var viewList: Boolean get() = p.getBoolean("viewList", true); set(v) = p.edit().putBoolean("viewList", v).apply()
    var columns: Int get() = p.getInt("columns", 2).coerceIn(2, 8); set(v) = p.edit().putInt("columns", v.coerceIn(2, 8)).apply()
    var sortAsc: Boolean get() = p.getBoolean("sortAsc", false); set(v) = p.edit().putBoolean("sortAsc", v).apply()
    var sort: Int get() = p.getInt("sort", 0).coerceIn(0, 3); set(v) = p.edit().putInt("sort", v.coerceIn(0, 3)).apply()
    var subSize: Int get() = p.getInt("subSize", 18).coerceIn(10, 40); set(v) = p.edit().putInt("subSize", v.coerceIn(10, 40)).apply()
    var subBottom: Int get() = p.getInt("subBottom", 8).coerceIn(0, 40); set(v) = p.edit().putInt("subBottom", v.coerceIn(0, 40)).apply()
    var subBgSize: Int get() = p.getInt("subBgSize", 8).coerceIn(0, 30); set(v) = p.edit().putInt("subBgSize", v.coerceIn(0, 30)).apply()
    var subBgOpacity: Int get() = p.getInt("subBgOpacity", 50).coerceIn(0, 100); set(v) = p.edit().putInt("subBgOpacity", v.coerceIn(0, 100)).apply()
    var subBold: Boolean get() = p.getBoolean("subBold", true); set(v) = p.edit().putBoolean("subBold", v).apply()
    var subColor: Int get() = p.getInt("subColor", 0).coerceIn(0, 3); set(v) = p.edit().putInt("subColor", v.coerceIn(0, 3)).apply()
    var holdSpeed: Boolean get() = p.getBoolean("holdSpeed", true); set(v) = p.edit().putBoolean("holdSpeed", v).apply()
    var crashLog: Boolean get() = p.getBoolean("crashLog", false); set(v) = p.edit().putBoolean("crashLog", v).apply()
    var homeAll: Boolean get() = p.getBoolean("homeAll", false); set(v) = p.edit().putBoolean("homeAll", v).apply()
    var autoplay: Boolean get() = p.getBoolean("autoplay", true); set(v) = p.edit().putBoolean("autoplay", v).apply()
    var theme: Int get() = p.getInt("theme", 0).coerceIn(0, 2); set(v) = p.edit().putInt("theme", v.coerceIn(0, 2)).apply()
    var subOutline: Boolean get() = p.getBoolean("subOutline", true); set(v) = p.edit().putBoolean("subOutline", v).apply()
    var tapSeconds: Int get() = p.getInt("tapSeconds", 10).coerceIn(1, 120); set(v) = p.edit().putInt("tapSeconds", v.coerceIn(1, 120)).apply()
    var repeatDefault: Int get() = p.getInt("repeatDefault", 0).coerceIn(0, 3); set(v) = p.edit().putInt("repeatDefault", v.coerceIn(0, 3)).apply()
    var immersive: Boolean get() = p.getBoolean("immersive", false); set(v) = p.edit().putBoolean("immersive", v).apply()
    var backgroundPlay: Boolean get() = p.getBoolean("backgroundPlay", false); set(v) = p.edit().putBoolean("backgroundPlay", v).apply()
    var hideFade: Boolean get() = p.getBoolean("hideFade", false); set(v) = p.edit().putBoolean("hideFade", v).apply()
    var subBoldSize: Int get() = p.getInt("subBoldSize", 1).coerceIn(0, 3); set(v) = p.edit().putInt("subBoldSize", v.coerceIn(0, 3)).apply()
    var subOutlineSize: Int get() = p.getInt("subOutlineSize", 2).coerceIn(0, 10); set(v) = p.edit().putInt("subOutlineSize", v.coerceIn(0, 10)).apply()
    var tapSide: Boolean get() = p.getBoolean("tapSide", false); set(v) { p.edit().putBoolean("tapSide", v).apply(); if (v) p.edit().putBoolean("swipeVolumeBrightness", false).apply() }
    var swipeVolumeBrightness: Boolean get() = p.getBoolean("swipeVolumeBrightness", true); set(v) { p.edit().putBoolean("swipeVolumeBrightness", v).apply(); if (v) p.edit().putBoolean("tapSide", false).apply() }
    var swipeRefresh: Boolean get() = p.getBoolean("swipeRefresh", true); set(v) = p.edit().putBoolean("swipeRefresh", v).apply()
    var hiddenThumbFolders: String get() = p.getString("hiddenThumbFolders", "") ?: ""; set(v) = p.edit().putString("hiddenThumbFolders", v).apply()
    var folderOrder: String get() = p.getString("folderOrder", "") ?: ""; set(v) = p.edit().putString("folderOrder", v).apply()
    var folderSorts: String get() = p.getString("folderSorts", "") ?: ""; set(v) = p.edit().putString("folderSorts", v).apply()
    var cache: String get() = p.getString("cache", "") ?: ""; set(v) = p.edit().putString("cache", v).apply()
    var defaultDecoder: String get() = p.getString("defaultDecoder", "hw") ?: "hw"; set(v) = p.edit().putString("defaultDecoder", v).apply()
}


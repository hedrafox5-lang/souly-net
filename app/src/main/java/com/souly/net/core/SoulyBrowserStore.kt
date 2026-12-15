package com.souly.net.core

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HistoryItem(val title: String, val url: String, val ts: Long, val visitCount: Int = 1)
data class BookmarkItem(val title: String, val url: String, val tag: String = "عام")
data class CredentialEntry(val name: String, val url: String, val username: String, val password: String)
data class DownloadLogItem(
    val filename: String,
    val url: String,
    val ts: String,
    val localPath: String = "",
    val status: String = "مكتمل"
)

/**
 * Local persistent browser store for SoulyNet V2.7:
 * - History with visitCount + deduplicated Top-10 Most Visited URLs
 * - Full Bookmarks CRUD (add, edit, delete, tag, search, HTML/JSON import & export)
 * - Downloads log with local file paths + blob:/data: Base64 file writer
 * - Cookies JSON export/import + Credentials CSV + Backup/Restore
 */
object SoulyBrowserStore {

    private const val PREFS_NAME = "soulynet_browser_store"
    private const val KEY_HISTORY = "history_json"
    private const val KEY_BOOKMARKS = "bookmarks_json"
    private const val KEY_CREDS = "credentials_json"
    private const val KEY_DOWNLOADS = "downloads_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeUrlKey(rawUrl: String): String {
        val noFrag = rawUrl.trim().substringBefore("#")
        return if (noFrag.length > 8 && noFrag.endsWith("/")) noFrag.dropLast(1) else noFrag
    }

    fun recordHistory(context: Context, title: String, url: String) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:") || url.startsWith("blob:")) return
        val key = normalizeUrlKey(url)
        val arr = readArray(context, KEY_HISTORY)
        var prevVisits = 0
        val kept = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (normalizeUrlKey(o.optString("url")) == key) {
                prevVisits += o.optInt("visitCount", 1).coerceAtLeast(1)
            } else if (kept.size < 140) {
                kept.add(o)
            }
        }
        val next = JSONArray().apply {
            put(JSONObject().apply {
                put("title", title.ifBlank { key }.take(80))
                put("url", key)
                put("ts", System.currentTimeMillis())
                put("visitCount", prevVisits + 1)
            })
            kept.forEach { put(it) }
        }
        prefs(context).edit().putString(KEY_HISTORY, next.toString()).apply()
    }

    fun getHistory(context: Context): List<HistoryItem> {
        val arr = readArray(context, KEY_HISTORY)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            HistoryItem(
                title = o.optString("title"),
                url = o.optString("url"),
                ts = o.optLong("ts"),
                visitCount = o.optInt("visitCount", 1).coerceAtLeast(1)
            )
        }
    }

    fun getTopVisitedUnique(context: Context, limit: Int = 10): List<HistoryItem> {
        val dedup = LinkedHashMap<String, HistoryItem>()
        getHistory(context).forEach { item ->
            val k = normalizeUrlKey(item.url)
            if (k.isNotBlank()) {
                val existing = dedup[k]
                if (existing == null) {
                    dedup[k] = item.copy(url = k)
                } else {
                    dedup[k] = existing.copy(
                        visitCount = existing.visitCount + item.visitCount,
                        ts = maxOf(existing.ts, item.ts),
                        title = if (existing.title.isNotBlank()) existing.title else item.title
                    )
                }
            }
        }
        return dedup.values
            .sortedWith(compareByDescending<HistoryItem> { it.visitCount }.thenByDescending { it.ts })
            .take(limit)
    }

    fun isBookmarked(context: Context, url: String): Boolean {
        if (url.isBlank()) return false
        val key = normalizeUrlKey(url)
        return getBookmarks(context).any { normalizeUrlKey(it.url) == key }
    }

    fun toggleBookmark(context: Context, title: String, url: String, tag: String = "عام"): Boolean {
        val key = normalizeUrlKey(url)
        val arr = readArray(context, KEY_BOOKMARKS)
        val next = JSONArray()
        var removed = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (normalizeUrlKey(o.optString("url")) == key) {
                removed = true
            } else {
                next.put(o)
            }
        }
        if (!removed) {
            next.put(JSONObject().apply {
                put("title", title.ifBlank { key }.take(70))
                put("url", key)
                put("tag", tag.ifBlank { "عام" })
            })
        }
        prefs(context).edit().putString(KEY_BOOKMARKS, next.toString()).apply()
        return !removed
    }

    fun updateBookmark(context: Context, oldUrl: String, newTitle: String, newUrl: String, newTag: String) {
        val oldKey = normalizeUrlKey(oldUrl)
        val newKey = normalizeUrlKey(newUrl)
        val arr = readArray(context, KEY_BOOKMARKS)
        val next = JSONArray()
        var updated = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (normalizeUrlKey(o.optString("url")) == oldKey && !updated) {
                next.put(JSONObject().apply {
                    put("title", newTitle.ifBlank { newKey }.take(70))
                    put("url", newKey)
                    put("tag", newTag.ifBlank { "عام" })
                })
                updated = true
            } else {
                next.put(o)
            }
        }
        if (!updated && newKey.isNotBlank()) {
            next.put(JSONObject().apply {
                put("title", newTitle.ifBlank { newKey }.take(70))
                put("url", newKey)
                put("tag", newTag.ifBlank { "عام" })
            })
        }
        prefs(context).edit().putString(KEY_BOOKMARKS, next.toString()).apply()
    }

    fun deleteBookmark(context: Context, url: String) {
        val key = normalizeUrlKey(url)
        val arr = readArray(context, KEY_BOOKMARKS)
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (normalizeUrlKey(o.optString("url")) != key) next.put(o)
        }
        prefs(context).edit().putString(KEY_BOOKMARKS, next.toString()).apply()
    }

    fun getBookmarks(context: Context): List<BookmarkItem> {
        val arr = readArray(context, KEY_BOOKMARKS)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            BookmarkItem(
                title = o.optString("title"),
                url = o.optString("url"),
                tag = o.optString("tag", "عام").ifBlank { "عام" }
            )
        }
    }

    fun exportBookmarksJsonFile(context: Context): File {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SoulyNet_Backups")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, "soulynet_bookmarks.json")
        f.writeText(readArray(context, KEY_BOOKMARKS).toString(2))
        return f
    }

    fun getOmniboxSuggestions(context: Context, query: String): List<Pair<String, String>> {
        val q = query.trim().lowercase(Locale.ROOT)
        val out = mutableListOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()

        getBookmarks(context).forEach { b ->
            if (q.isEmpty() || b.title.lowercase(Locale.ROOT).contains(q) || b.url.lowercase(Locale.ROOT).contains(q)) {
                if (seen.add(b.url)) out.add("★ ${b.title}" to b.url)
            }
        }
        getHistory(context).forEach { h ->
            if (q.isEmpty() || h.title.lowercase(Locale.ROOT).contains(q) || h.url.lowercase(Locale.ROOT).contains(q)) {
                if (seen.add(h.url)) out.add("🕒 ${h.title} (×${h.visitCount})" to h.url)
            }
        }
        if (q.isNotEmpty()) {
            out.add("🔎 بحث Google: $query" to "https://www.google.com/search?q=${Uri.encode(query)}")
        }
        return out.take(7)
    }

    fun recordDownload(
        context: Context,
        filename: String,
        url: String,
        localPath: String = "",
        status: String = "جارٍ التنزيل"
    ) {
        val ts = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date())
        val resolvedPath = localPath.ifBlank {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), filename).absolutePath
        }
        val arr = readArray(context, KEY_DOWNLOADS)
        val next = JSONArray().apply {
            put(JSONObject().apply {
                put("filename", filename)
                put("url", url)
                put("ts", ts)
                put("localPath", resolvedPath)
                put("status", status)
            })
        }
        for (i in 0 until minOf(arr.length(), 60)) {
            next.put(arr.get(i))
        }
        prefs(context).edit().putString(KEY_DOWNLOADS, next.toString()).apply()
    }

    fun deleteDownload(context: Context, index: Int) {
        val arr = readArray(context, KEY_DOWNLOADS)
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            if (i != index) next.put(arr.get(i))
        }
        prefs(context).edit().putString(KEY_DOWNLOADS, next.toString()).apply()
    }

    fun saveBase64Download(context: Context, filename: String, dataUrl: String): File {
        val cleanName = filename.replace(Regex("[^a-zA-Z0-9._\\u0600-\\u06FF-]"), "_").ifBlank { "souly_file.bin" }
        val payload = dataUrl.substringAfter("base64,", "")
        val bytes = Base64.decode(payload, Base64.DEFAULT)
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val outFile = File(dir, cleanName)
        FileOutputStream(outFile).use { it.write(bytes) }
        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
        recordDownload(context, cleanName, dataUrl.take(80), outFile.absolutePath, "مكتمل")
        return outFile
    }

    fun getDownloads(context: Context): List<DownloadLogItem> {
        val arr = readArray(context, KEY_DOWNLOADS)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            DownloadLogItem(
                filename = o.optString("filename"),
                url = o.optString("url"),
                ts = o.optString("ts"),
                localPath = o.optString("localPath"),
                status = o.optString("status", "مكتمل")
            )
        }
    }

    fun getCredentials(context: Context): List<CredentialEntry> {
        val arr = readArray(context, KEY_CREDS)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            CredentialEntry(
                o.optString("name"),
                o.optString("url"),
                o.optString("username"),
                o.optString("password")
            )
        }
    }

    fun importChromePasswordsCsv(context: Context, csvText: String): Int {
        val lines = csvText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return 0
        val existing = readArray(context, KEY_CREDS)
        var added = 0
        lines.forEachIndexed { idx, line ->
            if (idx == 0 && line.lowercase(Locale.ROOT).contains("url") && line.lowercase(Locale.ROOT).contains("username")) {
                return@forEachIndexed
            }
            val cols = parseCsvLine(line)
            if (cols.size >= 4) {
                existing.put(JSONObject().apply {
                    put("name", cols[0].ifBlank { cols[1] })
                    put("url", cols[1])
                    put("username", cols[2])
                    put("password", cols[3])
                })
                added++
            }
        }
        prefs(context).edit().putString(KEY_CREDS, existing.toString()).apply()
        return added
    }

    fun exportChromePasswordsCsv(context: Context): String {
        val sb = StringBuilder("name,url,username,password\n")
        getCredentials(context).forEach { c ->
            sb.append(csvEsc(c.name)).append(',')
                .append(csvEsc(c.url)).append(',')
                .append(csvEsc(c.username)).append(',')
                .append(csvEsc(c.password)).append('\n')
        }
        return sb.toString()
    }

    fun buildAutofillJs(entry: CredentialEntry): String {
        val u = JSONObject.quote(entry.username)
        val p = JSONObject.quote(entry.password)
        return """
            (function() {
                var user = $u;
                var pass = $p;
                var passEl = document.querySelector('input[type="password"]');
                var userEl = document.querySelector('input[type="email"], input[name*="user" i], input[name*="email" i], input[type="text"]');
                function setVal(el, v) {
                    if (!el) return;
                    el.focus();
                    el.value = v;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                }
                if (userEl) setVal(userEl, user);
                if (passEl) setVal(passEl, pass);
                return (userEl || passEl) ? 'FILLED' : 'NO_FIELDS';
            })();
        """.trimIndent()
    }

    fun exportCookiesJson(url: String): String {
        val cm = CookieManager.getInstance()
        val raw = cm.getCookie(url) ?: ""
        val arr = JSONArray()
        raw.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
            val idx = pair.indexOf('=')
            arr.put(JSONObject().apply {
                put("name", pair.substring(0, idx).trim())
                put("value", pair.substring(idx + 1).trim())
            })
        }
        return JSONObject().apply {
            put("url", url)
            put("exported_at", System.currentTimeMillis())
            put("cookies", arr)
        }.toString(2)
    }

    fun importCookiesJson(jsonText: String): Int {
        val obj = JSONObject(jsonText)
        val url = obj.optString("url", "https://gemini.google.com")
        val arr = obj.optJSONArray("cookies") ?: return 0
        val cm = CookieManager.getInstance()
        var count = 0
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val name = c.optString("name")
            val value = c.optString("value")
            if (name.isNotBlank()) {
                cm.setCookie(url, "$name=$value; Path=/")
                count++
            }
        }
        cm.flush()
        return count
    }

    fun getBackupDirectory(): File {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(dl, "SoulyNet_Backups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun exportFullBackup(context: Context, config: SoulyNetConfig, activeUrl: String): File {
        val root = JSONObject().apply {
            put("version", "1.1.0")
            put("created_at", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            put("prefs", config.exportAllPrefsJson())
            put("history", readArray(context, KEY_HISTORY))
            put("bookmarks", readArray(context, KEY_BOOKMARKS))
            put("credentials", readArray(context, KEY_CREDS))
            put("downloads", readArray(context, KEY_DOWNLOADS))
            put("cookies", JSONObject(exportCookiesJson(activeUrl)))
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(getBackupDirectory(), "soulynet_backup_$stamp.json")
        outFile.writeText(root.toString(2))
        return outFile
    }

    fun restoreLatestBackup(context: Context, config: SoulyNetConfig): Pair<Boolean, String> {
        val dir = getBackupDirectory()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        val latest = files.firstOrNull() ?: return false to "لا توجد نسخ احتياطية في SoulyNet_Backups"
        return runCatching {
            val root = JSONObject(latest.readText())
            root.optJSONObject("prefs")?.let { config.importAllPrefsJson(it) }
            val ed = prefs(context).edit()
            root.optJSONArray("history")?.let { ed.putString(KEY_HISTORY, it.toString()) }
            root.optJSONArray("bookmarks")?.let { ed.putString(KEY_BOOKMARKS, it.toString()) }
            root.optJSONArray("credentials")?.let { ed.putString(KEY_CREDS, it.toString()) }
            root.optJSONArray("downloads")?.let { ed.putString(KEY_DOWNLOADS, it.toString()) }
            ed.apply()
            root.optJSONObject("cookies")?.let { importCookiesJson(it.toString()) }
            true to "تمت الاستعادة من ${latest.name}"
        }.getOrElse { e ->
            false to "فشل الاستعادة: ${e.message}"
        }
    }

    private fun readArray(context: Context, key: String): JSONArray {
        return runCatching {
            JSONArray(prefs(context).getString(key, "[]") ?: "[]")
        }.getOrElse { JSONArray() }
    }

    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        out.add(cur.toString().trim())
        return out
    }

    private fun csvEsc(v: String): String {
        val safe = v.replace("\"", "\"\"")
        return "\"$safe\""
    }
}

/**
 * @author aaronhuang
 * Loom Launcher v3.0.00 原创实现。Top Shelf 全部来源（极空间 Emby 媒体库、QQ音乐官方媒体
 * 会话、网页电视、自研 XTune 媒体会话、自研 Bolt IPTV Provider 随机台、自定义 JSON feed）
 * 以及播放位置/歌词解析等扩展能力，均由 aaronhuang 独立完成，非 Tigris 移植。
 */
package com.leslie.tvhome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Top Shelf content. Android TV's own channel API is empty on this TV (none of the installed
 * apps publish to it), so a few apps are filled from the service's public web API instead:
 * B站 popular videos, 斗鱼 live rooms, and the local extras — the ZSpace (极空间) media
 * library over its Emby-compatible port 8021, QQ音乐's now-playing media session, and the
 * xiao.bu.tv (网页电视) channel list.
 *
 * Settings can also point one dock app at a JSON URL. That feed is cached
 * with the same 15-minute policy. A bad address, unusable JSON, or a timeout
 * leaves the built-in feed for that package in place when one exists.
 */
object Shelf {
    /** [link] carries a live stream address for sources that the desktop plays itself (Bolt IPTV). */
    data class Item(val title: String, val meta: String, val image: String, val link: String = "")
    data class Source(val name: String, val fetch: () -> List<Item>)

    /** One user-entered feed, shown when [pkg] is focused in the dock. */
    data class Custom(val pkg: String, val url: String)

    internal enum class ShelfPick { CUSTOM, BUILTIN, NONE }

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"
    private const val TTL = 15 * 60_000L
    /** Built-in responses are small; the cap only stops a runaway body. */
    private const val BUILTIN_JSON_BYTES = 2 * 1024 * 1024

    @Volatile private var ctx: Context? = null
    fun init(c: Context) { ctx = c }

    /** Package → which public feed it shares. Both Bilibili clients use `bilibili`.
     *  Release build (BuildConfig.SHELF_PUBLISH_MODE=true) 只暴露 xtune + bolt 两个源；
     *  Debug build 保留全部 8 个源，方便自家峰米/红米调试。 */
    internal val builtInPackages: Map<String, String> = run {
        val all = mapOf(
            "com.xiaodianshi.tv.yst" to "bilibili",
            "com.tutu.myblbl" to "bilibili",
            "com.douyu.xl.douyutv" to "douyu",
            "com.zentraedi.zspace.tv" to "zspace",
            "com.tencent.qqmusictv" to "qqmusic",
            "xiao.bu.tv" to "xiaoChannels",
            "com.qqmusictv.tv" to "xtune",
            "io.opentv.live" to "bolt",
        )
        if (BuildConfig.SHELF_PUBLISH_MODE)
            all.filterValues { it == "xtune" || it == "bolt" }
        else all
    }

    /** (token, userId, fetchedAt); the media-library credential is a dedicated non-admin account.
     *  @author aaronhuang — 2026-12-06 修复：多线程 auth 时可能读到过期值，加 @Volatile。
     *  @author aaronhuang — 2026-12-06 二次修复：@Volatile 只保证可见性不保证原子性，多线程并发 focus zspace 时
     *  会同时发 auth 请求。auth 过程用 synchronized(zAuthLock) 包裹。 */
    @Volatile
    private var zAuth: Triple<String, String, Long>? = null
    private val zAuthLock = Any()

    private data class Cached(val at: Long, val name: String, val items: List<Item>)

    /**
     *  @author aaronhuang — 2026-12-06 优化：原实现是 getter，每次访问都重建 Map，focus 切换频繁时产生不必要 GC。
     *  改成 lazy val 一次性构建。
     */
    private val sources: Map<String, Source> by lazy {
        builtInPackages.mapValues { (_, kind) ->
            when (kind) {
                "bilibili" -> Source(I18n.text(R.string.i18n_shelf_001), ::bilibili)
                "douyu" -> Source(I18n.text(R.string.i18n_shelf_002), ::douyu)
                "zspace" -> Source(I18n.text(R.string.i18n_shelf_007), ::zspace)
                "qqmusic" -> Source(I18n.text(R.string.i18n_shelf_008), { mediaNowPlaying("com.tencent.qqmusictv") })
                "xtune" -> Source(I18n.text(R.string.i18n_shelf_010), { mediaNowPlaying("com.qqmusictv.tv") })
                "bolt" -> Source(I18n.text(R.string.i18n_shelf_011), ::bolt)
                else -> Source(I18n.text(R.string.i18n_shelf_009), ::xiaoChannels)
            }
        }
    }
    private val cache = HashMap<String, Cached>()
    private val shownName = HashMap<String, String>()

    /**
     * Custom wins only when the linked package matches and the body was usable.
     * Otherwise a known package keeps its built-in feed.
     */
    internal fun pickShelf(pkg: String, custom: Custom?, customOk: Boolean): ShelfPick {
        val linked = custom?.pkg?.trim().orEmpty()
        val url = custom?.url?.trim().orEmpty()
        if (linked == pkg && ShelfLimits.isHttpUrl(url) && customOk) return ShelfPick.CUSTOM
        if (pkg in builtInPackages) return ShelfPick.BUILTIN
        return ShelfPick.NONE
    }

    fun has(pkg: String, custom: Custom? = null) = pickShelf(pkg, custom, customOk = true) != ShelfPick.NONE

    fun sourceName(pkg: String) = synchronized(cache) {
        shownName[pkg] ?: sources[pkg]?.name ?: ""
    }

    /** Items for [pkg], cached for a while; empty if the app has no shelf or the network failed.
     *  @param force When true, bypasses the in-memory cache so the caller can pull a fresh batch
     *  before the TTL expires (used by HomeActivity's timed refresh interval).
     *  @author aaronhuang — 2026-12-05 修复：HomeActivity 定时刷新被 Shelf 层 TTL 挡住。 */
    fun items(pkg: String, custom: Custom? = null, force: Boolean = false): List<Item> {
        if (pickShelf(pkg, custom, customOk = true) == ShelfPick.CUSTOM) {
            val url = custom!!.url.trim()
            val key = "custom\u0000$pkg\u0000$url"
            if (!force) readCache(key, pkg)?.let { return it }
            val fetched = try {
                fetchCustom(url)
            } catch (e: Exception) {
                Log.w("Shelf", "custom $pkg failed", e)
                null
            }
            if (!fetched.isNullOrEmpty()) {
                val name = I18n.text(R.string.shelf_custom_source)
                writeCache(key, pkg, name, fetched)
                return fetched
            }
        }
        val src = sources[pkg] ?: return emptyList()
        // The media-session and Bolt sources are live: refetch on every focus so a track change
        // or a new random channel shows at once.
        if (builtInPackages[pkg] in LIVE_KINDS || force)
            return try { src.fetch() } catch (e: Exception) { Log.w("Shelf", "$pkg failed", e); emptyList() }
        readCache(pkg, pkg)?.let { return it }
        val list = try {
            src.fetch()
        } catch (e: Exception) {
            Log.w("Shelf", "$pkg failed", e)
            emptyList()
        }
        if (list.isNotEmpty()) writeCache(pkg, pkg, src.name, list)
        return list
    }


    private val LIVE_KINDS = setOf("qqmusic", "xtune", "bolt")

    /** Now playing from a music app's media session; empty unless a track is set. */
    private fun mediaNowPlaying(pkgName: String): List<Item> {
        val c = ctx ?: return emptyList()
        val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as? android.media.session.MediaSessionManager ?: return emptyList()
        // Passing our own notification listener gives access to every active session;
        // getActiveSessions(null) only returns the caller's own sessions on this firmware.
        val sessions = try { msm.getActiveSessions(android.content.ComponentName(c, RevivalListener::class.java)) } catch (e: Exception) {
            Log.w("Shelf", "$pkgName sessions failed", e)
            return emptyList()
        }
        for (s in sessions) {
            if (s.packageName != pkgName) continue
            val meta = s.metadata ?: continue
            // Both players fill MediaDescription rather than the raw bundle keys.
            val desc = meta.description
            val title = desc.title?.toString() ?: continue
            val artist = desc.subtitle?.toString() ?: ""
            val icon = desc.iconUri?.toString() ?: ""
            val img = if (ShelfLimits.isHttpUrl(icon)) icon else ""
            return listOf(Item(title, artist, img))
        }
        return emptyList()
    }

    /**
     * bolt IPTV: one random channel per focus, read from its read-only provider
     * (content://com.bolt.iptv.search/channels). [Item.link] carries the stream address so the
     * desktop can play this very channel in the top shelf.
     */
    private fun bolt(): List<Item> {
        val c = ctx ?: return emptyList()
        val rows = ArrayList<Triple<String, String, String>>()
        try {
            c.contentResolver.query(
                android.net.Uri.parse("content://com.bolt.iptv.search/channels"), null, null, null, null,
            )?.use { cur ->
                val iName = cur.getColumnIndex("name")
                val iGroup = cur.getColumnIndex("category")
                val iUrl = cur.getColumnIndex("target_uri")
                val iLogo = cur.getColumnIndex("logo_url")
                while (cur.moveToNext()) {
                    val name = if (iName >= 0) cur.getString(iName).orEmpty() else ""
                    val url = if (iUrl >= 0) cur.getString(iUrl).orEmpty() else ""
                    if (name.isBlank() || !ShelfLimits.isHttpUrl(url)) continue
                    val group = if (iGroup >= 0) cur.getString(iGroup).orEmpty() else ""
                    val logo = if (iLogo >= 0) cur.getString(iLogo).orEmpty() else ""
                    if (logo.isNotBlank() && !ShelfLimits.isHttpUrl(logo)) continue
                    rows.add(Triple(name, group, url))
                }
            }
        } catch (e: Exception) {
            Log.w("Shelf", "bolt provider failed", e)
            return emptyList()
        }
        Log.i("Shelf", "bolt channels=${rows.size}")
        if (rows.isEmpty()) return emptyList()
        val pick = rows.random()
        return listOf(Item(pick.first, pick.second.ifBlank { I18n.text(R.string.i18n_shelf_012) }, "", pick.third))
    }

    /** Playback position (ms) of a music session, or null when nothing is playing. */
    fun playingPosition(pkgName: String = "com.tencent.qqmusictv"): Long? {
        val c = ctx ?: return null
        val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as? android.media.session.MediaSessionManager ?: return null
        val sessions = try { msm.getActiveSessions(android.content.ComponentName(c, RevivalListener::class.java)) } catch (e: Exception) { return null }
        for (s in sessions) if (s.packageName == pkgName) return s.playbackState?.position
        return null
    }

    /** A timed lyric line parsed from an LRC track. */
    data class LyricLine(val timeMs: Long, val text: String)

    @Volatile private var lyricCache: Pair<String, Pair<List<LyricLine>?, Long>>? = null

    /** LRC lines for a track (cached per track), or null when the lyrics service has none. */
    fun lyrics(title: String, artist: String): List<LyricLine>? {
        if (title.isBlank()) return null
        val key = "$title\u0001$artist"
        val hit = lyricCache
        if (hit != null && hit.first == key) {
            val (lines, at) = hit.second
            // Successful lookups stick for the whole track; failures retry after a minute.
            if (lines != null || System.currentTimeMillis() - at < 60_000L) return lines
        }
        val lines = try { fetchLyrics(title, artist) } catch (e: Exception) { Log.w("Shelf", "lyrics failed", e); null }
        lyricCache = key to (lines to System.currentTimeMillis())
        return lines
    }

    private fun fetchLyrics(title: String, artist: String): List<LyricLine>? {
        // NetEase's public search + lyric endpoints need no login for most tracks.
        // The TV's network to NetEase is slow at times, so use a generous timeout here.
        val q = java.net.URLEncoder.encode("$title $artist", "UTF-8")
        val search = String(getSlow("http://music.163.com/api/search/get?s=$q&type=1&offset=0&limit=5"), Charsets.UTF_8)
        val songs = JSONObject(search).getJSONObject("result").optJSONArray("songs") ?: return null
        var songId = -1L
        for (i in 0 until songs.length()) {
            val s = songs.getJSONObject(i)
            val name = s.optString("name", "")
            val arts = s.optJSONArray("artists")
            var artStr = ""
            if (arts != null) for (k in 0 until arts.length()) artStr += arts.getJSONObject(k).optString("name", "") + " "
            // Prefer an exact title with the right artist; a cover of the same song is also fine.
            if (name.contains(title) && (artist.isEmpty() || artStr.contains(artist))) { songId = s.getLong("id"); break }
        }
        if (songId == -1L && songs.length() > 0) songId = songs.getJSONObject(0).getLong("id")
        val lrc = String(getSlow("http://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1"), Charsets.UTF_8)
        val lrcObj = JSONObject(lrc).optJSONObject("lrc") ?: return null
        val raw = lrcObj.optString("lyric", "")
        if (raw.isBlank()) return null
        return parseLrc(raw)
    }

    private val META_PREFIX = Regex("""^(作词|作曲|编曲|制作人?|监制|混音|录音|企划|统筹|发行|出品|吉他|贝斯|鼓|键盘|弦乐|和声|OP|SP|ISRC|专辑|时长|类型|语言|流派)""")

    private fun parseLrc(raw: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (line in raw.split("\n")) {
            val m = Regex("""\[(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?]""").find(line) ?: continue
            val mm = m.groupValues[1].toLong()
            val ss = m.groupValues[2].toLong()
            val ff = m.groupValues[3]
            val frac = when (ff.length) {
                1 -> ff.toLong() * 100
                2 -> ff.toLong() * 10
                3 -> ff.take(3).toLong()
                else -> 0L
            }
            val text = line.substring(m.range.last + 1).trim()
            // Skip NetEase's metadata header rows (作词/作曲/编曲/制作人/监制/...).
            if (text.isNotEmpty() && !META_PREFIX.containsMatchIn(text))
                out.add(LyricLine(mm * 60_000 + ss * 1000 + frac, text))
        }
        out.sortBy { it.timeMs }
        return out
    }

    /** xiao.bu.tv (Web TV)'s built-in channel list, mirrored from its bundled M3U (20 CCTV channels). */
    fun xiaoChannels(): List<Item> = listOf(
        Item("CCTV-1 综合", "央视频道", ""), Item("CCTV-2 财经", "央视频道", ""),
        Item("CCTV-3 综艺", "央视频道", ""), Item("CCTV-4 中文国际（亚）", "央视频道", ""),
        Item("CCTV-5 体育", "央视频道", ""), Item("CCTV-5+ 体育赛事", "央视频道", ""),
        Item("CCTV-6 电影", "央视频道", ""), Item("CCTV-7 国防军事", "央视频道", ""),
        Item("CCTV-8 电视剧", "央视频道", ""), Item("CCTV-9 纪录", "央视频道", ""),
        Item("CCTV-10 科教", "央视频道", ""), Item("CCTV-11 戏曲", "央视频道", ""),
        Item("CCTV-12 社会与法", "央视频道", ""), Item("CCTV-13 新闻", "央视频道", ""),
        Item("CCTV-14 少儿", "央视频道", ""), Item("CCTV-15 音乐", "央视频道", ""),
        Item("CCTV-16 奥林匹克", "央视频道", ""), Item("CCTV-17 农业农村", "央视频道", ""),
        Item("CCTV-4 中文国际（欧）", "央视频道", ""), Item("CCTV-4 中文国际（美）", "央视频道", ""),
    )

    /** Downloads (or reads from the disk cache) an item's picture. */
    fun image(ctx: Context, url: String): Bitmap? {
        if (!ShelfLimits.isHttpUrl(url)) return null
        val dir = File(ctx.cacheDir, "shelf").apply { mkdirs() }
        val f = File(dir, Integer.toHexString(url.hashCode()) + ".jpg")
        if (!f.exists()) try {
            val tmp = File(dir, f.name + ".part")
            tmp.writeBytes(get(url, ShelfLimits.MAX_IMAGE_BYTES))
            tmp.renameTo(f)
            // Keep the cache small: the newest 60 pictures.
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
        } catch (e: Exception) {
            Log.w("Shelf", "image $url failed", e)
            return null
        }
        return decodeCapped(f.path)
            ?.let(::trimBars)
            ?.let(::darken)
            // Start the GPU upload now, off the frame that first shows it.
            ?.also { it.prepareToDraw() }
    }

    private fun fetchCustom(url: String): List<Item>? {
        val text = get(url, ShelfLimits.MAX_JSON_BYTES).toString(Charsets.UTF_8)
        val parsed = ShelfJson.parse(text) ?: return null
        if (parsed.isEmpty()) return null
        return parsed.map { Item(it.title, it.meta, it.image) }
    }

    private fun readCache(key: String, pkg: String): List<Item>? = synchronized(cache) {
        val hit = cache[key] ?: return null
        if (System.currentTimeMillis() - hit.at >= TTL) return null
        shownName[pkg] = hit.name
        hit.items
    }

    private fun writeCache(key: String, pkg: String, name: String, items: List<Item>) {
        synchronized(cache) {
            cache[key] = Cached(System.currentTimeMillis(), name, items)
            shownName[pkg] = name
        }
    }

    private fun decodeCapped(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = ShelfLimits.sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
            // darken() bakes the scrim into this bitmap; immutable would force a full-size copy.
            inMutable = true
        }
        return BitmapFactory.decodeFile(path, opts)?.also {
            Log.i("Shelf", "art ${it.width}x${it.height} ${it.config} mutable=${it.isMutable}")
        }
    }

    /**
     * Bakes the scrim that keeps the title readable into the picture itself:
     * a full-screen gradient layer on top would cost the TV's GPU three more
     * full-screen passes on every frame of a cross-fade.
     */
    private fun darken(b: Bitmap): Bitmap {
        val out = if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true).also { b.recycle() }
        ShelfScrim().apply { setBounds(0, 0, out.width, out.height) }.draw(android.graphics.Canvas(out))
        return out
    }

    /** Live-stream covers are often letterboxed; cut the black bars so the picture fills the screen. */
    private fun trimBars(b: Bitmap): Bitmap {
        fun dark(y: Int): Boolean {
            var max = 0
            for (k in 0 until 32) {
                val c = b.getPixel(k * (b.width - 1) / 31, y)
                max = maxOf(max, (c shr 16) and 255, (c shr 8) and 255, c and 255)
            }
            return max < 28
        }
        var top = 0
        while (top < b.height / 4 && dark(top)) top++
        var bottom = b.height
        while (bottom > b.height * 3 / 4 && dark(bottom - 1)) bottom--
        if (top < 4 && b.height - bottom < 4) return b
        return Bitmap.createBitmap(b, 0, top, b.width, bottom - top).also { b.recycle() }
    }

    private fun bilibili(): List<Item> {
        val list = JSONObject(get("https://api.bilibili.com/x/web-interface/popular?ps=12&pn=1", BUILTIN_JSON_BYTES).decodeToString())
            .getJSONObject("data").getJSONArray("list")
        return (0 until list.length()).map { list.getJSONObject(it) }.map { v ->
            Item(
                v.optString("title"),
                I18n.text(R.string.i18n_shelf_003, v.getJSONObject("owner").optString("name"), count(v.getJSONObject("stat").optLong("view"))),
                v.optString("pic").replace("http://", "https://") + "@1280w_720h_1c.jpg",
            )
        }
    }

    private fun douyu(): List<Item> {
        val list = JSONObject(get("https://www.douyu.com/japi/weblist/apinc/allpage/6/1", BUILTIN_JSON_BYTES).decodeToString())
            .getJSONObject("data").getJSONArray("rl")
        return (0 until list.length()).map { list.getJSONObject(it) }
            .filter { it.optString("rs16").isNotEmpty() }
            .take(12)
            .map { r ->
                Item(
                    r.optString("rn"),
                    I18n.text(R.string.i18n_shelf_004, r.optString("nn"), r.optString("c2name"), count(r.optLong("ol"))),
                    // "/dy4" is the 1280×720 JPEG rendition of the AVIF cover.
                    r.optString("rs16").substringBeforeLast('/') + "/dy4",
                )
            }
    }

    /** ZSpace (极空间) media library: Emby-compatible API on port 8021, dedicated media-library account.
     *  @author aaronhuang — 2026-12-06 修复：host 为空时直接返回；auth 过程用 synchronized 包裹避免并发请求。 */
    private fun zspace(): List<Item> {
        val c = ctx ?: return emptyList()
        val p = Prefs(c)
        val host = p.zspaceHost.trim()
        if (host.isEmpty() || p.zspaceUser.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val auth = zAuth?.takeIf { now - it.third < 6 * 3600_000L }
            ?: synchronized(zAuthLock) {
                // Double-check after acquiring lock: another thread may have just auth'd.
                zAuth?.takeIf { System.currentTimeMillis() - it.third < 6 * 3600_000L } ?: run {
                    val body = JSONObject().put("Username", p.zspaceUser).put("Pw", p.zspacePass).toString()
                    val o = JSONObject(post("http://$host:8021/Users/AuthenticateByName", body,
                        mapOf("X-Emby-Authorization" to
                            "MediaBrowser Client=\"Loom\", Device=\"TV\", DeviceId=\"loom-shelf\", Version=\"1.0\"")).decodeToString())
                    val t = o.optString("AccessToken")
                    val uid = o.optJSONObject("User")?.optString("Id")
                    if (t.isEmpty() || uid.isNullOrEmpty()) {
                        Log.i("Shelf", "zspace auth failed uid=${uid ?: ""} tokenLen=${t.length} body=${o.toString().take(160)}")
                        return@synchronized null
                    }
                    Triple(t, uid, System.currentTimeMillis()).also { zAuth = it }
                }
            } ?: return emptyList()
        val (token, userId) = auth.first to auth.second
        val url = "http://$host:8021/Users/$userId/Items?Recursive=true" +
            "&IncludeItemTypes=Movie,Series&Limit=12&SortBy=DateCreated&SortOrder=Descending" +
            "&Fields=ProductionYear,CommunityRating,BackdropImageTags,PrimaryImageAspectRatio"
        val body = get(url, mapOf("X-Emby-Token" to token)).decodeToString()
        val root = JSONObject(body)
        Log.i("Shelf", "zspace items=${root.optJSONArray("Items")?.length() ?: -1}")
        val arr = root.optJSONArray("Items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val it = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optString("Id")
            val name = it.optString("Name")
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val year = it.optInt("ProductionYear", 0)
            val rating = it.optDouble("CommunityRating", 0.0)
            val meta = listOf(
                if (year > 0) year.toString() else null,
                if (rating > 0) "★${rating}" else null,
            ).filterNotNull().joinToString(" · ")
            // 16:9 backdrop when present (media library scrapes one for most titles), else the portrait poster.
            val bd = it.optJSONArray("BackdropImageTags")
            val img = if (bd != null && bd.length() > 0)
                "http://$host:8021/Items/$id/Images/Backdrop?maxWidth=1920&X-Emby-Token=$token"
            else
                "http://$host:8021/Items/$id/Images/Primary?maxWidth=1280&X-Emby-Token=$token"
            Item(name, meta, img)
        }
    }

    private fun count(n: Long): String = if (I18n.isChinese()) {
        when {
            n >= 100_000_000 -> I18n.text(R.string.i18n_shelf_005, n / 100_000_000.0)
            n >= 10_000 -> I18n.text(R.string.i18n_shelf_006, n / 10_000.0)
            else -> n.toString()
        }
    } else {
        when {
            n >= 1_000_000 -> I18n.text(R.string.i18n_shelf_005, n / 1_000_000.0)
            n >= 1_000 -> I18n.text(R.string.i18n_shelf_006, n / 1_000.0)
            else -> n.toString()
        }
    }

    private fun get(url: String, maxBytes: Int = BUILTIN_JSON_BYTES): ByteArray =
        get(url, headers = emptyMap(), maxBytes = maxBytes)

    /** 本地定制（极空间 Emby 接口要带 X-Emby-Token）。 */
    private fun get(url: String, headers: Map<String, String>, maxBytes: Int = ShelfLimits.MAX_JSON_BYTES): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 8000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        // B站's API answers with an empty body when sent a Referer from outside its pages.
        if ("douyu" in url) c.setRequestProperty("Referer", "https://www.douyu.com/")
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val advertised = c.contentLengthLong
            if (advertised > maxBytes) throw java.io.IOException("response too large")
            return c.inputStream.use { ShelfLimits.readAtMost(it, maxBytes) }
        } finally {
            c.disconnect()
        }
    }

    /** Like [get] but with a generous timeout for slow endpoints (lyrics). */
    private fun getSlow(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", UA)
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun post(url: String, body: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 8000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", UA)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toByteArray()) }
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }
}

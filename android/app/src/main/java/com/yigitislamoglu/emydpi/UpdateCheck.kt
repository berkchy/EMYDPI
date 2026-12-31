package com.yigitislamoglu.emydpi

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/**
 * GitHub'daki küçük sürüm dosyasını okur ve yeni sürümü haber verir. İndirme ve kurma kullanıcıya kalır.
 * Dosyadan yalnızca sürüm numarası alınır; indirme adresi burada, sabit depodan oluşturulur.
 */
object UpdateCheck {
    private const val REPO = "berkchy/EMYDPI"
    private const val CHANNEL_ID = "emydpi_update"
    private const val NOTIF_ID = 1003
    private val INTERVAL_MS = TimeUnit.SECONDS.toMillis(20)
    private val NAME = Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}(-(beta|rc)\.\d{1,3})?""")
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "emydpi-update").apply { isDaemon = true } }
    private val busy = AtomicBoolean(false)

    data class Release(val code: Long, val name: String) {
        val apkUrl: String get() = "https://github.com/$REPO/releases/download/android-$name/EMYDPI-Android.apk"
    }

    fun parse(text: String): Release? = runCatching {
        val o = JSONObject(text)
        val name = o.getString("versionName")
        val code = o.getLong("versionCode")
        if (code > 0 && NAME.matches(name)) Release(code, name) else null
    }.getOrNull()

    private fun installedCode(ctx: Context): Long =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    private fun installedName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()

    /** Bilinen son sürüm kurulu olandan yeniyse döner. İnternete çıkmaz. */
    fun available(ctx: Context): Release? {
        val rel = EmyPrefs.getKnownRelease(ctx) ?: return null
        if (rel.name == installedName(ctx)) return null
        return rel.takeIf { it.code > installedCode(ctx) }
    }

    /**
     * Sonucu [done] ile arka plan iş parçacığında bildirir; false ise GitHub'a ulaşılamadı.
     * [force] yoksa 20 saniyelik aralığa uyar; otomatik kontrol hep açıktır.
     */
    fun check(context: Context, force: Boolean = false, done: ((Boolean) -> Unit)? = null) {
        val ctx = context.applicationContext
        if (!force) {
            val age = System.currentTimeMillis() - EmyPrefs.getLastUpdateCheck(ctx)
            if (age in 0 until INTERVAL_MS) {
                // Son kontrol yakın: ağa çıkma ama o sırada bildirilemeyen bir güncelleme kaldıysa şimdi haber ver
                exec.execute { runCatching { notifyOnce(ctx) } }
                return
            }
        }
        if (!busy.compareAndSet(false, true)) return
        exec.execute {
            var ok = false
            try {
                val rel = fetch()
                if (rel != null) {
                    ok = true
                    EmyPrefs.setKnownRelease(ctx, rel)
                    EmyPrefs.setLastUpdateCheck(ctx, System.currentTimeMillis())
                    // Manuel kontrolde de haber ver: eskiden force kontrolü bildirimi atlıyor, 12 saatlik aralığı dolduruyordu
                    notifyOnce(ctx)
                    EmyState.notifyState()
                }
            } catch (_: Exception) {
            } finally {
                busy.set(false)
                done?.invoke(ok)
            }
        }
    }

    private fun fetch(): Release? {
        // Esas alınan en güncel yayınlanmış sürümdür (latest release etiketi);
        // main'deki surum.json bir sonraki (henüz yayınlanmamış) sürüme işaret ediyor olabilir.
        val tag = fetchLatestTag()
        val relName = tag?.removePrefix("android-")
        if (tag != null && relName != null && NAME.matches(relName)) {
            // Etiketlendiği andaki surum.json → versionCode/sürüm adı tutarlı gelir
            val tagged = runCatching { get("https://raw.githubusercontent.com/$REPO/$tag/android/surum.json") }
                .getOrNull()?.let { parse(it) }
            if (tagged != null && tagged.name == relName) return tagged
            // Etiket dosyası okunamadıysa bu turu boş geç; olmayan sürümü var sayma
            return null
        }
        // Yayın etiketi alınamadıysa (ağ sorunu) eski yol: main'deki surum.json
        val urls = listOf(
            "https://raw.githubusercontent.com/$REPO/main/android/surum.json",
            "https://api.github.com/repos/$REPO/contents/android/surum.json?ref=main"
        )
        for (u in urls) runCatching { get(u) }.getOrNull()?.let { parse(it) }?.let { return it }
        return null
    }

    /** github.com/releases/latest yönlendirmesini izleyerek en güncel sürüm etiketini alır (API sınırına takılmaz). */
    private fun fetchLatestTag(): String? {
        val c = try {
            (URL("https://github.com/$REPO/releases/latest").openConnection() as HttpsURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "EMYDPI-Android")
            }
        } catch (_: Exception) {
            return null
        }
        try {
            c.responseCode
            val finalUrl = c.url?.toString().orEmpty()
            return finalUrl.substringAfter("/releases/tag/", "").takeIf { it.isNotBlank() && !it.contains('/') }
        } catch (_: Exception) {
            return null
        } finally {
            c.disconnect()
        }
    }

    private fun get(url: String, accept: String = "application/vnd.github.raw+json"): String? {
        val c = URL(url).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.useCaches = false
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "EMYDPI-Android")
            if (c.responseCode != 200) return null
            // Tam gövdeyi oku: commit/release JSON'ları 4 KB'dan büyük, kesilirse parse bozulur
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    fun downloadIntent(rel: Release): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(rel.apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // APK indirme (ilerleme + SHA256 doğrulama) ve native kurulum ekranı

    private val dlExec = Executors.newSingleThreadExecutor { r -> Thread(r, "emydpi-download").apply { isDaemon = true } }
    private val dlBusy = AtomicBoolean(false)

    fun apkFile(ctx: Context, rel: Release): File =
        File(File(ctx.cacheDir, "updates").apply { mkdirs() }, "EMYDPI-${rel.name}.apk")

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(8192)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** APK'yı indirir, .sha256 yan dosyasıyla doğrular. Çağrılar arka planda yapılır. */
    fun downloadApk(
        context: Context,
        rel: Release,
        onProgress: (Int) -> Unit,
        onDone: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!dlBusy.compareAndSet(false, true)) return
        val ctx = context.applicationContext
        dlExec.execute {
            var out: File? = null
            try {
                val f = apkFile(ctx, rel)
                out = f
                val conn = (URL(rel.apkUrl).openConnection() as HttpsURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "EMYDPI-Android")
                }
                if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong
                var sum = 0L
                conn.inputStream.use { ins ->
                    f.outputStream().use { os ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            os.write(buf, 0, n)
                            sum += n
                            if (total > 0) onProgress(((sum * 100) / total).toInt())
                        }
                    }
                }
                // SHA256 yan dosyası varsa doğrula (yoksa indirmeyi kabul et)
                val expected = runCatching {
                    val c = (URL(rel.apkUrl + ".sha256").openConnection() as HttpsURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 15_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "EMYDPI-Android")
                    }
                    if (c.responseCode in 200..299) c.inputStream.bufferedReader().readText().trim().split(Regex("\\s+")).firstOrNull() else null
                }.getOrNull()
                if (!expected.isNullOrBlank() && expected.lowercase() != sha256Of(f)) {
                    throw IllegalStateException("İndirilen dosya doğrulanamadı.")
                }
                dlBusy.set(false)
                onDone(f)
            } catch (e: Exception) {
                runCatching { out?.delete() }
                dlBusy.set(false)
                onError(e.message ?: "İndirme başarısız oldu.")
            }
        }
    }

    fun canInstall(ctx: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ||
            runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun installPermissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Native Android paket kurulum ekranını açar ("Güncelle" diyaloğu). */
    fun installerIntent(ctx: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // Aynı sürüm için bir kez bildirim gönder.
    private fun notifyOnce(ctx: Context) {
        val rel = available(ctx) ?: return
        if (EmyPrefs.getNotifiedCode(ctx) >= rel.code) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        // Bildirim izni yoksa "haber verildi" sayma; izin verilince gösterilsin.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Yeni sürümler", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val download = PendingIntent.getActivity(
            ctx, 3, downloadIntent(rel), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Bildirim içeriği: yeni sürüm + o sürüme ait commit (hash, mesaj, yazan) + yazar avatarı
        val commit = fetchCommitForTagSync("android-${rel.name}")
        val avatar = commit?.avatarUrl?.takeIf { it.isNotBlank() }?.let { loadAvatarBitmap(ctx, it) }
            ?: commit?.author?.takeIf { it.isNotBlank() }?.let { monogramBitmap(ctx, it) }
        val title = "EMYDPI ${rel.name} çıktı"
        val msg = commit?.message?.takeIf { it.isNotBlank() } ?: "Yeni sürüm yayınlandı. Güncellemek için dokun."
        val big = buildString {
            append("Yeni sürüm: ${rel.name} (sürüm kodu ${rel.code})")
            if (commit != null) {
                append("\nCommit: ${commit.sha}")
                append("\n${commit.message}")
                if (commit.author.isNotBlank()) append("\nYazan: ${commit.author}")
            }
            append("\nGüncellemek için dokun.")
        }
        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_shield)
            .setContentTitle(title)
            .setContentText(msg)
            .setContentIntent(AutoStart.openAppIntent(ctx))
            .addAction(0, "İndir", download)
            .setAutoCancel(true)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(big))
        if (commit != null && commit.author.isNotBlank()) builder.setSubText(commit.author)
        if (avatar != null) builder.setLargeIcon(avatar)
        nm.notify(NOTIF_ID, builder.build())
        EmyPrefs.setNotifiedCode(ctx, rel.code)
    }

    private fun parseCommit(o: JSONObject): CommitInfo {
        val c = o.optJSONObject("commit") ?: JSONObject()
        val aObj = c.optJSONObject("author")
        val topAuthor = o.optJSONObject("author")
        val login = topAuthor?.optString("login").orEmpty()
        return CommitInfo(
            sha = o.optString("sha").take(7),
            message = c.optString("message").lineSequence().firstOrNull()?.trim().orEmpty().ifBlank { "(mesaj yok)" },
            author = login.ifBlank { aObj?.optString("name").orEmpty() },
            date = aObj?.optString("date").orEmpty(),
            url = o.optString("html_url"),
            avatarUrl = topAuthor?.optString("avatar_url").orEmpty()
        )
    }

    /** Etikete ait commit'i senkron çeker (bildirim arka plan iş parçacığından çağrılır). */
    private fun fetchCommitForTagSync(tag: String): CommitInfo? {
        val byTag = runCatching {
            val txt = get("https://api.github.com/repos/$REPO/commits/${Uri.encode(tag)}", "application/vnd.github+json")
            if (!txt.isNullOrBlank()) parseCommit(JSONObject(txt)) else null
        }.getOrNull()
        val result = byTag ?: runCatching {
            val arr = JSONArray(get("https://api.github.com/repos/$REPO/commits?per_page=1", "application/vnd.github+json"))
            if (arr.length() > 0) parseCommit(arr.getJSONObject(0)) else null
        }.getOrNull()
        // Commit yazarının avatarı yoksa profil adına göre kullanıcıdan tamamla
        if (result != null && result.avatarUrl.isBlank() && result.author.isNotBlank()) {
            val av = runCatching {
                val txt = get("https://api.github.com/users/${Uri.encode(result.author)}", "application/vnd.github+json")
                if (!txt.isNullOrBlank()) JSONObject(txt).optString("avatar_url") else ""
            }.getOrNull().orEmpty()
            if (av.isNotBlank()) return result.copy(avatarUrl = av)
        }
        return result
    }

    private val avatarCache = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val avatarCacheTime = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val AVATAR_MEM_TTL_MS = TimeUnit.HOURS.toMillis(1)

    private fun avatarFile(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "avatars").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$key.img")
    }

    private fun sizedAvatarUrl(url: String): String =
        if (url.contains('?')) "$url&size=144" else "$url?size=144"

    private data class AvatarFetch(val bmp: Bitmap? = null, val notModified: Boolean = false, val etag: String = "")

    private fun loadAvatarOnce(url: String, etag: String): AvatarFetch {
        val c = try {
            (URL(sizedAvatarUrl(url)).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "EMYDPI-Android")
                setRequestProperty("Accept", "image/jpeg,image/png,*/*")
                if (etag.isNotBlank()) setRequestProperty("If-None-Match", etag)
            }
        } catch (_: Exception) {
            return AvatarFetch()
        }
        try {
            if (c.responseCode == 304) return AvatarFetch(notModified = true)
            if (c.responseCode !in 200..299) return AvatarFetch()
            val bmp = c.inputStream.use { BitmapFactory.decodeStream(it) } ?: return AvatarFetch()
            val scaled = if (bmp.width > 144 || bmp.height > 144) Bitmap.createScaledBitmap(bmp, 144, 144, true) else bmp
            return AvatarFetch(scaled, etag = c.getHeaderField("ETag").orEmpty())
        } catch (_: Exception) {
            return AvatarFetch()
        } finally {
            c.disconnect()
        }
    }

    private fun fetchAvatarBitmap(url: String, etag: String): AvatarFetch {
        var r = AvatarFetch()
        var attempt = 0
        while (attempt < 2 && r.bmp == null && !r.notModified) {
            r = loadAvatarOnce(url, etag)
            attempt++
            if (r.bmp == null && !r.notModified && attempt < 2) runCatching { Thread.sleep(400) }
        }
        return r
    }

    private fun decodeAvatarFile(f: File): Bitmap? =
        if (f.exists()) runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() else null

    private fun saveAvatarFile(f: File, bmp: Bitmap, etag: String) {
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(f)) tmp.copyTo(f, overwrite = true)
            if (etag.isNotBlank()) File(f.parentFile, f.name + ".etag").writeText(etag)
        }
    }

    /**
     * Avatarı bellek + disk cache'inden verir; süre dolunca ETag ile doğrular.
     * Avatar güncellenmişse sunucu yeni resmi döner ve cache yenilenir, değişmemişse 304 ile cache kullanılır.
     */
    private fun loadAvatarBitmap(ctx: Context, url: String): Bitmap? {
        val appCtx = ctx.applicationContext
        val now = System.currentTimeMillis()
        val mem = avatarCache[url]
        if (mem != null && now - (avatarCacheTime[url] ?: 0L) < AVATAR_MEM_TTL_MS) return mem
        val file = avatarFile(appCtx, url)
        val etagFile = File(file.parentFile, file.name + ".etag")
        val etag = runCatching { if (etagFile.exists()) etagFile.readText().trim() else "" }.getOrDefault("")
        val fetched = fetchAvatarBitmap(url, etag)
        val bmp = when {
            fetched.notModified -> decodeAvatarFile(file)
            fetched.bmp != null -> {
                saveAvatarFile(file, fetched.bmp, fetched.etag)
                fetched.bmp
            }
            else -> decodeAvatarFile(file) // ağ yoksa eski cache
        }
        if (bmp != null) {
            avatarCache[url] = bmp
            avatarCacheTime[url] = now
        }
        return bmp
    }

    /** UI listesi için avatarı arka planda çeker; sonucu daire kırpılmış [Bitmap] olarak bildirir. */
    fun fetchAvatarCircle(ctx: Context, url: String, done: (Bitmap?) -> Unit) {
        if (url.isBlank()) {
            done(null)
            return
        }
        exec.execute {
            done(runCatching { loadAvatarBitmap(ctx, url)?.let { circleCrop(it) } }.getOrNull())
        }
    }

    private fun circleCrop(src: Bitmap): Bitmap {
        val size = minOf(src.width, src.height)
        val x = (src.width - size) / 2
        val y = (src.height - size) / 2
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(src, -x.toFloat(), -y.toFloat(), paint)
        return out
    }

    /** Avatar indirilemezse yazarın baş harfiyle tonal bir yer tutucu üretir. */
    fun monogramBitmap(ctx: Context, name: String): Bitmap {
        val size = 144
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint().apply { color = ContextCompat.getColor(ctx, R.color.md_primary_container) }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(ctx, R.color.md_on_primary_container)
            textSize = 64f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val initial = name.trim().take(1).uppercase().ifBlank { "E" }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(initial, size / 2f, y, paint)
        return bmp
    }

    /** Güncelleme kurulduysa eski bildirimi kaldır. */
    fun clearIfUpdated(ctx: Context) {
        if (available(ctx) == null) ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    // GitHub repo bilgileri: son sürüm + son commitler (Güncelleme ekranı UI'ı için)

    data class CommitInfo(val sha: String, val message: String, val author: String, val date: String, val url: String, val avatarUrl: String = "")

    data class ReleaseInfo(val tag: String, val name: String, val publishedAt: String, val body: String, val url: String, val apkSize: Long)

    fun fetchCommits(count: Int = 8, done: (List<CommitInfo>) -> Unit) {
        exec.execute {
            val list = runCatching {
                val arr = JSONArray(get("https://api.github.com/repos/$REPO/commits?per_page=$count", "application/vnd.github+json"))
                (0 until arr.length()).map { i -> parseCommit(arr.getJSONObject(i)) }
            }.getOrDefault(emptyList())
            done(list)
        }
    }

    fun fetchLatestRelease(done: (ReleaseInfo?) -> Unit) {
        exec.execute {
            val info = runCatching {
                val o = JSONObject(get("https://api.github.com/repos/$REPO/releases/latest", "application/vnd.github+json"))
                var size = 0L
                o.optJSONArray("assets")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val a = arr.getJSONObject(i)
                        if (a.optString("name") == "EMYDPI-Android.apk") size = a.optLong("size")
                    }
                }
                ReleaseInfo(
                    tag = o.optString("tag_name"),
                    name = o.optString("name"),
                    publishedAt = o.optString("published_at"),
                    body = o.optString("body"),
                    url = o.optString("html_url"),
                    apkSize = size
                )
            }.getOrNull()
            done(info)
        }
    }
}

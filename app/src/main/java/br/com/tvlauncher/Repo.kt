package br.com.tvlauncher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class AppEntry(val pkg: String, val label: String, val tv: Boolean, val intent: Intent) {
    @Volatile var bmp: Bitmap? = null
    @Volatile var accent: Int = 0xFF8FA3B8.toInt()
    @Volatile var custom: Boolean = false
}

object Repo {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun customFile(c: Context, pkg: String) = File(c.filesDir, "img_$pkg.png")

    /** Lê os apps realmente instalados na TV (apps de TV primeiro) e aplica a ordem salva. */
    fun load(c: Context): MutableList<AppEntry> {
        val pm = c.packageManager
        val seen = HashSet<String>()
        val out = ArrayList<AppEntry>()
        for (cat in arrayOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm.queryIntentActivities(q, 0)) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == c.packageName || !seen.add(ai.packageName)) continue
                val launch = Intent(Intent.ACTION_MAIN).addCategory(cat)
                    .setClassName(ai.packageName, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                val e = AppEntry(ai.packageName, ri.loadLabel(pm).toString(), cat == Intent.CATEGORY_LEANBACK_LAUNCHER, launch)
                build(c, e)
                out.add(e)
            }
        }
        val order = prefs(c).getString("order", "")!!.split(",").filter { it.isNotEmpty() }
        out.sortWith(compareBy<AppEntry>(
            { order.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } },
            { if (it.tv) 0 else 1 },
            { it.label.lowercase() }
        ))
        return out
    }

    fun saveOrder(c: Context, l: List<AppEntry>) {
        prefs(c).edit().putString("order", l.joinToString(",") { it.pkg }).apply()
    }

    /** Monta a imagem do app: personalizada > banner de TV do app > ícone com nome. */
    fun build(c: Context, e: AppEntry) {
        val pm = c.packageManager
        val f = customFile(c, e.pkg)
        var b: Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        e.custom = b != null
        if (b == null) {
            val ai = try { pm.getActivityInfo(e.intent.component!!, 0) } catch (x: Exception) { null }
            if (ai != null) {
                val banner = ai.loadBanner(pm)
                b = if (banner != null) toBmp(banner, 320, 180) else compose(ai.loadIcon(pm), e.label)
            }
        }
        e.bmp = b
        if (b != null) e.accent = accentOf(b)
    }

    private fun toBmp(d: Drawable, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(b))
        return b
    }

    private fun compose(icon: Drawable, label: String): Bitmap {
        val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 320f, 180f, 0xFF27313A.toInt(), 0xFF11171C.toInt(), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, 320f, 180f, p)
        p.shader = null
        icon.setBounds(40, 54, 112, 126)
        icon.draw(cv)
        p.color = Color.WHITE
        p.textSize = 30f
        p.typeface = Typeface.DEFAULT_BOLD
        val n = p.breakText(label, true, 160f, null)
        cv.drawText(label, 0, n, 128f, 100f, p)
        return b
    }

    /** Cor de destaque do app = pixel mais "vivo" da imagem. */
    fun accentOf(b: Bitmap): Int {
        val s = Bitmap.createScaledBitmap(b, 24, 14, true)
        val hsv = FloatArray(3)
        var best = 0f
        var col = 0
        for (y in 0 until 14) for (x in 0 until 24) {
            val c = s.getPixel(x, y)
            if (Color.alpha(c) < 200) continue
            Color.colorToHSV(c, hsv)
            val sc = hsv[1] * hsv[2]
            if (sc > best) { best = sc; col = c }
        }
        if (best < 0.18f) return 0xFF8FA3B8.toInt()
        Color.colorToHSV(col, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.6f)
        hsv[2] = hsv[2].coerceAtLeast(0.85f)
        return Color.HSVToColor(hsv)
    }

    /** Baixa (URL) ou copia (arquivo escolhido) a imagem e guarda reduzida na memória do app. */
    fun saveCustom(c: Context, pkg: String, src: String): Boolean = try {
        val bytes = fetch(c, src)
        val raw = if (bytes == null) null else decode(bytes, 640)
        if (raw == null) false else {
            FileOutputStream(customFile(c, pkg)).use { raw.compress(Bitmap.CompressFormat.PNG, 100, it) }
            true
        }
    } catch (e: Exception) { false }

    private fun fetch(c: Context, src: String): ByteArray? {
        val ins = if (src.startsWith("http", true)) {
            val con = URL(src).openConnection() as HttpURLConnection
            con.connectTimeout = 8000
            con.readTimeout = 10000
            con.instanceFollowRedirects = true
            con.setRequestProperty("User-Agent", "Mozilla/5.0")
            con.inputStream
        } else c.contentResolver.openInputStream(Uri.parse(src))
        val s0 = ins ?: return null
        return s0.use { s ->
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var tot = 0
            var big = false
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                tot += n
                if (tot > 12_000_000) { big = true; break }
                bo.write(buf, 0, n)
            }
            if (big) null else bo.toByteArray()
        }
    }

    private fun decode(b: ByteArray, maxW: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= maxW) s *= 2
        val bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        return if (bm.width > maxW) Bitmap.createScaledBitmap(bm, maxW, bm.height * maxW / bm.width, true) else bm
    }
}

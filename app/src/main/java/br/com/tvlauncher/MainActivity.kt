package br.com.tvlauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max
import kotlin.math.min

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val REQ_IMG = 1
private const val REQ_ROLE = 2

class MainActivity : Activity() {
    private var u = 10f                    // 1% da largura da tela: tudo escala junto
    private val apps = ArrayList<AppEntry>()
    private var sel = 0
    private var zone = 0                   // 0 = lista de apps, 1 = barra inferior
    private var dockSel = 0
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var backdrop: Backdrop
    private lateinit var rail: RecyclerView
    private lateinit var lm: RailLM
    private lateinit var railAdapter: RailAdapter
    private lateinit var heroImg: ImageView
    private lateinit var heroName: TextView
    private lateinit var wifi: ImageView
    private lateinit var panel: FrameLayout
    private lateinit var panelBox: LinearLayout
    private val dock = ArrayList<LinearLayout>()
    private val panelRows = ArrayList<TextView>()
    private val panelActs = ArrayList<() -> Unit>()
    private var panelOpen = false
    private var panelSel = 0

    // ---------- montagem da tela ----------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        u = resources.displayMetrics.widthPixels / 100f
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        val root = FrameLayout(this)
        backdrop = Backdrop(this)
        backdrop.ambient = Repo.prefs(this).getBoolean("ambient", true)
        root.addView(backdrop, MATCH, MATCH)

        // lista de apps (esquerda)
        val itemH = (6.7f * u).toInt()
        val pad = max(0, (resources.displayMetrics.heightPixels - itemH) / 2)
        lm = RailLM(this, u)
        railAdapter = RailAdapter(apps, u) { it == sel && zone == 0 }
        rail = RecyclerView(this).apply {
            layoutManager = lm
            adapter = railAdapter
            itemAnimator = null
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = false
            setHasFixedSize(true)
            setPadding(0, pad, 0, pad)
        }
        root.addView(rail, FrameLayout.LayoutParams((24f * u).toInt(), MATCH).apply { leftMargin = (1.6f * u).toInt() })

        // destaque do app (centro)
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heroImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, 1.3f * u) }
            }
            clipToOutline = true
            setBackgroundColor(0x33000000)
        }
        hero.addView(heroImg, LinearLayout.LayoutParams((23f * u).toInt(), (12.9f * u).toInt()))
        heroName = tv("", 3.6f, true).apply { setPadding(0, (1.6f * u).toInt(), 0, 0) }
        hero.addView(heroName)
        hero.addView(tv("OK abre o app  ·  segure OK para personalizar", 1.25f, false, 0xFFB5CCBF.toInt())
            .apply { setPadding(0, (0.9f * u).toInt(), 0, 0) })
        root.addView(hero, FrameLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = (28f * u).toInt(); topMargin = (11f * u).toInt() })

        // wifi + data + hora (canto superior direito)
        val st = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        wifi = ImageView(this).apply { setImageResource(R.drawable.ic_wifi); setColorFilter(Color.WHITE) }
        st.addView(wifi, LinearLayout.LayoutParams((2.3f * u).toInt(), (2.3f * u).toInt()).apply { rightMargin = (1.6f * u).toInt() })
        st.addView(clock("EEE, d MMM", 1.5f, false), LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = (1.6f * u).toInt() })
        st.addView(clock("HH:mm", 2.3f, true))
        root.addView(st, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
            topMargin = (2.2f * u).toInt(); rightMargin = (3f * u).toInt()
        })

        // barra inferior
        val dockRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(R.drawable.ic_home to "Início", R.drawable.ic_settings to "Configurações", R.drawable.ic_brush to "Personalizar")
            .forEach { (ic, label) -> dockBtn(ic, label).also { dock.add(it); dockRow.addView(it) } }
        root.addView(dockRow, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (2.2f * u).toInt()
        })

        // painel "Personalizar"
        panelBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pd = (2.2f * u).toInt()
            setPadding(pd, pd, pd, pd)
            background = GradientDrawable().apply {
                cornerRadius = 1.6f * u
                setColor(0xF2121A17.toInt())
                setStroke(max(1, (0.1f * u).toInt()), 0x33FFFFFF)
            }
        }
        panel = FrameLayout(this).apply { setBackgroundColor(0xB0000000.toInt()); visibility = View.GONE }
        panel.addView(panelBox, FrameLayout.LayoutParams((46f * u).toInt(), WRAP, Gravity.CENTER))
        root.addView(panel, MATCH, MATCH)

        setContentView(root)
        refreshDock()
        updateHero()
        load()
    }

    private fun tv(t: String, size: Float, bold: Boolean, color: Int = Color.WHITE) = TextView(this).apply {
        text = t
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun clock(fmt: String, size: Float, bold: Boolean) = TextClock(this).apply {
        format12Hour = fmt
        format24Hour = fmt
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun dockBtn(icon: Int, label: String): LinearLayout {
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        b.gravity = Gravity.CENTER
        b.layoutParams = LinearLayout.LayoutParams((8f * u).toInt(), (5.4f * u).toInt()).apply {
            leftMargin = (0.5f * u).toInt(); rightMargin = (0.5f * u).toInt()
        }
        val iv = ImageView(this)
        iv.setImageResource(icon)
        iv.setColorFilter(Color.WHITE)
        b.addView(iv, LinearLayout.LayoutParams((1.9f * u).toInt(), (1.9f * u).toInt()))
        b.addView(tv(label, 1.0f, false).apply { setPadding(0, (0.4f * u).toInt(), 0, 0); maxLines = 1 })
        return b
    }

    // ---------- apps ----------
    private fun load() {
        Thread {
            val list = Repo.load(this)
            runOnUiThread { if (!isDestroyed) setApps(list) }
        }.start()
    }

    private fun setApps(list: List<AppEntry>) {
        val keep = apps.getOrNull(sel)?.pkg ?: Repo.prefs(this).getString("last", null)
        apps.clear()
        apps.addAll(list)
        railAdapter.notifyDataSetChanged()
        sel = max(0, apps.indexOfFirst { it.pkg == keep })
        rail.post { lm.scrollToPositionWithOffset(sel, 0); refreshRail() }
        updateHero()
    }

    private fun isMusic(p: String) = listOf("spotify", "music", "deezer", "tidal", "soundcloud", "radio").any { p.contains(it, true) }

    private fun updateHero() {
        val e = apps.getOrNull(sel)
        heroImg.setImageBitmap(e?.bmp)
        heroName.text = e?.label ?: "Procurando apps…"
        if (e != null) {
            backdrop.setAccent(e.accent)
            backdrop.waves = isMusic(e.pkg)
            Repo.prefs(this).edit().putString("last", e.pkg).apply()
        }
    }

    private fun refreshRail() {
        for (i in 0 until rail.childCount) {
            val v = rail.getChildAt(i) as? PillView ?: continue
            v.sel = rail.getChildAdapterPosition(v) == sel && zone == 0
        }
    }

    private fun select(i: Int) {
        if (apps.isEmpty()) return
        val n = i.coerceIn(0, apps.size - 1)
        if (n == sel) return
        sel = n
        rail.smoothScrollToPosition(n)
        refreshRail()
        updateHero()
    }

    private fun setZone(z: Int, d: Int = dockSel) {
        zone = z
        dockSel = d
        refreshRail()
        refreshDock()
    }

    private fun refreshDock() {
        dock.forEachIndexed { i, b ->
            val on = zone == 1 && i == dockSel
            b.background = GradientDrawable().apply {
                cornerRadius = 1.1f * u
                setColor(if (on) 0x3CFFFFFF else 0x1CFFFFFF)
                setStroke(max(1, ((if (on) 0.24f else 0.1f) * u).toInt()), if (on) 0xFFD8FFF0.toInt() else 0x26FFFFFF)
            }
            val s = if (on) 1.1f else 1f
            b.animate().scaleX(s).scaleY(s).setDuration(140).start()
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ---------- controle remoto ----------
    private fun isOk(c: Int) = c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER || c == KeyEvent.KEYCODE_NUMPAD_ENTER

    override fun onKeyDown(code: Int, ev: KeyEvent): Boolean {
        if (panelOpen) {
            when {
                code == KeyEvent.KEYCODE_DPAD_UP -> { panelSel = max(0, panelSel - 1); refreshPanel() }
                code == KeyEvent.KEYCODE_DPAD_DOWN -> { panelSel = min(panelActs.size - 1, panelSel + 1); refreshPanel() }
                isOk(code) && ev.repeatCount == 0 -> panelActs.getOrNull(panelSel)?.invoke()
                code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU -> closePanel()
            }
            return true
        }
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { if (zone == 0) select(sel + 1) }
            code == KeyEvent.KEYCODE_DPAD_UP -> { if (zone == 1) setZone(0) else select(sel - 1) }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { if (zone == 0) setZone(1, 0) else setZone(1, min(2, dockSel + 1)) }
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { if (zone == 1) { if (dockSel == 0) setZone(0) else setZone(1, dockSel - 1) } }
            isOk(code) -> { if (ev.repeatCount == 0) ev.startTracking() }
            code == KeyEvent.KEYCODE_MENU -> openPanel()
            code == KeyEvent.KEYCODE_BACK -> { }
            else -> return super.onKeyDown(code, ev)
        }
        return true
    }

    override fun onKeyUp(code: Int, ev: KeyEvent): Boolean {
        if (isOk(code) && !panelOpen && ev.isTracking && !ev.isCanceled) {
            activate()
            return true
        }
        return super.onKeyUp(code, ev)
    }

    override fun onKeyLongPress(code: Int, ev: KeyEvent): Boolean {
        if (isOk(code) && !panelOpen && zone == 0) {
            openPanel()
            return true
        }
        return super.onKeyLongPress(code, ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* launcher não fecha com Voltar */ }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)          // botão Home apertado de novo
        if (panelOpen) closePanel()
        setZone(0)
    }

    private fun activate() {
        if (zone == 0) {
            val e = apps.getOrNull(sel) ?: return
            try { startActivity(e.intent) } catch (x: Exception) { toast("Não foi possível abrir ${e.label}") }
        } else when (dockSel) {
            0 -> { setZone(0); select(0) }
            1 -> try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (x: Exception) { toast("Configurações indisponíveis") }
            else -> openPanel()
        }
    }

    // ---------- painel Personalizar ----------
    private fun openPanel(keep: Int = 0) {
        val e = apps.getOrNull(sel)
        panelBox.removeAllViews()
        panelRows.clear()
        panelActs.clear()
        panelBox.addView(tv("Personalizar", 2.4f, true))
        panelBox.addView(tv(if (e != null) "App selecionado: ${e.label}" else "Nenhum app encontrado", 1.25f, false, 0xFFA9C4B6.toInt())
            .apply { setPadding(0, (0.5f * u).toInt(), 0, (1f * u).toInt()) })

        fun row(t: String, a: () -> Unit) {
            val r = tv(t, 1.5f, false).apply {
                setPadding((1.4f * u).toInt(), (1f * u).toInt(), (1.4f * u).toInt(), (1f * u).toInt())
            }
            panelBox.addView(r, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = (0.35f * u).toInt() })
            panelRows.add(r)
            panelActs.add(a)
        }

        if (e != null) {
            row("Imagem do app: escolher arquivo") { pickFile() }
            row("Imagem do app: colar URL") { askUrl() }
            if (e.custom) row("Remover imagem personalizada") { removeImg() }
            row("Mover app para cima") { move(-1) }
            row("Mover app para baixo") { move(1) }
        }
        row("Definir como launcher padrão") { setDefault() }
        row("Luz ambiente: " + (if (backdrop.ambient) "ligada" else "desligada")) { toggleAmbient() }
        row("Fechar") { closePanel() }

        panelSel = keep.coerceIn(0, panelActs.size - 1)
        panelOpen = true
        panel.visibility = View.VISIBLE
        refreshPanel()
    }

    private fun refreshPanel() {
        panelRows.forEachIndexed { i, r ->
            val on = i == panelSel
            r.setTextColor(if (on) Color.WHITE else 0xFFB8CBC0.toInt())
            r.background = if (on) GradientDrawable().apply {
                cornerRadius = 1f * u
                setColor(0x33FFFFFF)
                setStroke(max(1, (0.2f * u).toInt()), apps.getOrNull(sel)?.accent ?: Color.WHITE)
            } else null
        }
    }

    private fun closePanel() {
        panelOpen = false
        panel.visibility = View.GONE
    }

    private fun toggleAmbient() {
        backdrop.ambient = !backdrop.ambient
        Repo.prefs(this).edit().putBoolean("ambient", backdrop.ambient).apply()
        openPanel(panelSel)
    }

    private fun move(d: Int) {
        val j = sel + d
        if (j < 0 || j >= apps.size) return
        java.util.Collections.swap(apps, sel, j)
        Repo.saveOrder(this, apps)
        sel = j
        railAdapter.notifyDataSetChanged()
        rail.post { lm.scrollToPositionWithOffset(sel, 0); refreshRail() }
    }

    // ---------- imagem do app ----------
    private fun pickFile() {
        closePanel()
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            startActivityForResult(i, REQ_IMG)
        } catch (x: Exception) {
            toast("Esta TV não tem seletor de arquivos. Use a opção \"colar URL\".")
        }
    }

    private fun askUrl() {
        closePanel()
        val et = EditText(this)
        et.hint = "https://..."
        et.setSingleLine()
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("URL da imagem")
            .setView(et)
            .setPositiveButton("Salvar") { _, _ -> applyImage(et.text.toString().trim()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == REQ_IMG && res == RESULT_OK) data?.data?.let { applyImage(it.toString()) }
    }

    private fun applyImage(src: String) {
        val e = apps.getOrNull(sel) ?: return
        if (src.isEmpty()) return
        toast("Carregando imagem…")
        Thread {
            val ok = Repo.saveCustom(this, e.pkg, src)
            if (ok) Repo.build(this, e)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (ok) {
                    railAdapter.notifyItemChanged(apps.indexOf(e))
                    updateHero()
                    toast("Imagem aplicada")
                } else toast("Não consegui usar essa imagem")
            }
        }.start()
    }

    private fun removeImg() {
        closePanel()
        val e = apps.getOrNull(sel) ?: return
        Repo.customFile(this, e.pkg).delete()
        Thread {
            Repo.build(this, e)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                railAdapter.notifyItemChanged(apps.indexOf(e))
                updateHero()
            }
        }.start()
    }

    // ---------- launcher padrão ----------
    private fun setDefault() {
        closePanel()
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_HOME)) { toast("Este já é o launcher padrão"); return }
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE)
                    return
                }
            } catch (x: Exception) { /* tenta o próximo método */ }
        }
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            return
        } catch (x: Exception) { /* tenta o próximo método */ }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Definir como launcher padrão")
            .setMessage(
                "Esta TV não oferece essa opção nas configurações.\n\n" +
                "Jeito mais seguro (Chromecast com Google TV): instale o app Button Mapper e faça o botão Home " +
                "abrir \"Meu Launcher\".\n\n" +
                "Jeito avançado (ADB, por sua conta e risco, em alguns Google TV pode travar o boot):\n" +
                "adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx\n" +
                "adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith\n\n" +
                "Para desfazer: troque disable-user por enable nos dois comandos.\n\n" +
                "Em TVs Android TV comuns (Sony, TCL, Shield...), apertar Home costuma perguntar qual launcher usar."
            )
            .setPositiveButton("Entendi", null)
            .show()
    }

    // ---------- wifi e ciclo de vida ----------
    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { runOnUiThread { refreshNet() } }
        override fun onLost(network: Network) { runOnUiThread { refreshNet() } }
        override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) { runOnUiThread { refreshNet() } }
    }

    private fun refreshNet() {
        if (isDestroyed) return
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val ok = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        wifi.alpha = if (ok) 1f else 0.3f
    }

    private val reloadRun = Runnable { load() }
    private val pkgRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            ui.removeCallbacks(reloadRun)
            ui.postDelayed(reloadRun, 1500)
        }
    }

    override fun onStart() {
        super.onStart()
        try {
            getSystemService(ConnectivityManager::class.java).registerNetworkCallback(NetworkRequest.Builder().build(), netCb)
        } catch (x: Exception) { }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, pkgRx, f, ContextCompat.RECEIVER_EXPORTED)
        refreshNet()
    }

    override fun onStop() {
        super.onStop()
        try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCb) } catch (x: Exception) { }
        try { unregisterReceiver(pkgRx) } catch (x: Exception) { }
    }

    override fun onResume() { super.onResume(); backdrop.running = true }
    override fun onPause() { super.onPause(); backdrop.running = false }
}

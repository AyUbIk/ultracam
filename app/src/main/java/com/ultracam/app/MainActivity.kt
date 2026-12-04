package com.ultracam.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.ultracam.app.camera.CamSettings
import com.ultracam.app.camera.CameraController
import com.ultracam.app.camera.CameraInfo
import com.ultracam.app.gl.Geometry
import com.ultracam.app.gl.GlRenderer
import com.ultracam.app.gl.ViewportMath
import com.ultracam.app.look.Category
import com.ultracam.app.look.LookCatalog
import com.ultracam.app.look.LookProfile
import com.ultracam.app.look.LutBuilder
import com.ultracam.app.look.ManualState
import com.ultracam.app.look.Mod
import com.ultracam.app.look.ModuleState
import com.ultracam.app.look.ParamBuilder
import com.ultracam.app.look.Scene
import com.ultracam.app.media.MediaSaver
import com.ultracam.app.record.VideoRecorder
import com.ultracam.app.ui.FocusRingView
import com.ultracam.app.ui.GridView
import com.ultracam.app.ui.IconView
import com.ultracam.app.ui.LookCard
import com.ultracam.app.ui.PKind
import com.ultracam.app.ui.Param
import com.ultracam.app.ui.ParamRail
import com.ultracam.app.ui.ShutterView
import com.ultracam.app.ui.Ui
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class MainActivity : Activity(), GlRenderer.Callback, CameraController.Callback {

    // ───────── состояние ─────────
    private lateinit var prefs: SharedPreferences
    private lateinit var renderer: GlRenderer
    private lateinit var camera: CameraController
    private lateinit var orientationListener: OrientationEventListener
    private val io = Executors.newSingleThreadExecutor()

    private var profile: LookProfile = LookCatalog.profiles[0]
    private val mods = ModuleState()
    private val manual = ManualState()
    private var activeScene: Scene? = null

    @Volatile private var videoMode = false
    private var front = false
    private var zoom = 1f
    private var torch = false
    private var deviceRot = 0
    private var recording = false
    private var recStartMs = 0L

    private var optPng = false
    private var optHd = true
    private var optHq = false
    private var rotFix = 0   // ручная поправка поворота кадра: 0/90/180/270
    private var optHud = true
    private var optGrid = false
    private var optOverlay = true
    private var optRaw = false

    private var surfaceValid = false
    private var surfaceW = 0
    private var surfaceH = 0
    private var topInset = 0
    private var bottomInset = 0

    private var catIndex = 0
    private var adjustTab = 0
    private var lastIso = 0
    private var lastExpNs = 0L
    private var lastFps = 0f
    private var perfLevel = 0
    private var lastUri: Uri? = null
    private var lastIsVideo = false
    private var errorShown = false

    // ───────── вью ─────────
    private lateinit var root: FrameLayout
    private lateinit var surfaceView: SurfaceView
    private lateinit var gridView: GridView
    private lateinit var focusRing: FocusRingView
    private lateinit var topBar: LinearLayout
    private lateinit var torchBtn: IconView
    private lateinit var settingsBtn: IconView
    private lateinit var nameText: TextView
    private lateinit var infoText: TextView
    private lateinit var recText: TextView
    private lateinit var toastText: TextView
    private lateinit var bottom: LinearLayout
    private lateinit var zoomPill: TextView
    private lateinit var adjustPanel: LinearLayout
    private lateinit var tabManual: TextView
    private lateinit var tabMods: TextView
    private lateinit var rail: ParamRail
    private lateinit var catRow: LinearLayout
    private lateinit var cardRow: LinearLayout
    private lateinit var cardScroll: HorizontalScrollView
    private lateinit var controls: LinearLayout
    private lateinit var thumb: ImageView
    private lateinit var modeBtn: IconView
    private lateinit var shutter: ShutterView
    private lateinit var adjustBtn: IconView
    private lateinit var flipBtn: IconView
    private lateinit var flashView: View
    private val cardMap = HashMap<String, LookCard>()
    private val sceneCards = ArrayList<LookCard>()

    private fun flp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
    private fun llp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    // ───────────────────────── жизненный цикл ─────────────────────────

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        prefs = getSharedPreferences("ultracam", MODE_PRIVATE)
        loadPrefs()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        renderer = GlRenderer(this)
        renderer.setRotationFix(rotFix)
        camera = CameraController(this, this)
        buildUi()
        setContentView(root)

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val snapped = ((o + 45) / 90 * 90) % 360
                if (snapped != deviceRot) {
                    deviceRot = snapped
                    renderer.setDeviceRotation(snapped)
                    rotateIcons()
                }
            }
        }
        selectProfile(profile, false)
        rebuildRail()
    }

    override fun onResume() {
        super.onResume()
        orientationListener.enable()
        if (hasPerm(Manifest.permission.CAMERA)) startAll() else requestPerms()
    }

    override fun onPause() {
        if (recording) {
            recording = false
            shutter.recording = false
            renderer.stopRecording()
        }
        camera.closeBlocking(1800)
        renderer.stop()
        orientationListener.disable()
        super.onPause()
    }

    override fun onDestroy() {
        camera.release()
        io.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (adjustPanel.visibility == View.VISIBLE) showAdjust(false) else super.onBackPressed()
    }

    private fun hasPerm(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun requestPerms() {
        val list = ArrayList<String>()
        list.add(Manifest.permission.CAMERA)
        list.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT <= 28) list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        requestPermissions(list.toTypedArray(), 11)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        // при успехе запуск произойдёт в onResume, который система вызывает сразу после диалога
        if (!hasPerm(Manifest.permission.CAMERA)) {
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Нужен доступ к камере")
                .setMessage("UltraCam — это камера. Разрешите доступ в настройках приложения.")
                .setPositiveButton("Настройки") { _, _ ->
                    val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    i.data = Uri.fromParts("package", packageName, null)
                    startActivity(i)
                }
                .setNegativeButton("Закрыть", null)
                .show()
        }
    }

    private fun startAll() {
        renderer.start()
        if (surfaceValid) renderer.setWindowSurface(surfaceView.holder.surface, surfaceW, surfaceH)
        updateViewArea()
        renderer.setDeviceRotation(deviceRot)
        reopenCamera()
    }

    private fun reopenCamera() {
        if (!hasPerm(Manifest.permission.CAMERA)) return
        camera.close { camera.open(front) }
    }

    // ───────────────────────── настройки (prefs) ─────────────────────────

    private fun loadPrefs() {
        optPng = prefs.getBoolean("png", false)
        optHd = prefs.getBoolean("hd", true)
        optHq = prefs.getBoolean("hq", false)
        optHud = prefs.getBoolean("hud", true)
        optGrid = prefs.getBoolean("grid", false)
        optOverlay = prefs.getBoolean("overlay", true)
        optRaw = prefs.getBoolean("raw", false)
        rotFix = prefs.getInt("rotfix", 0)
        front = prefs.getBoolean("front", false)
        profile = LookCatalog.byId(prefs.getString("profile", LookCatalog.profiles[0].id) ?: LookCatalog.profiles[0].id)
        catIndex = profile.category.ordinal
    }

    private fun savePrefs() {
        prefs.edit()
            .putBoolean("png", optPng).putBoolean("hd", optHd).putBoolean("hq", optHq)
            .putBoolean("hud", optHud).putBoolean("grid", optGrid).putBoolean("overlay", optOverlay).putBoolean("raw", optRaw)
            .putBoolean("front", front).putString("profile", profile.id).putInt("rotfix", rotFix)
            .apply()
    }

    // ───────────────────────── построение интерфейса ─────────────────────────

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(h: SurfaceHolder) {
            surfaceValid = true
        }

        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
            surfaceValid = true
            surfaceW = w
            surfaceH = hgt
            renderer.setWindowSurface(h.surface, w, hgt)
            updateViewArea()
        }

        override fun surfaceDestroyed(h: SurfaceHolder) {
            surfaceValid = false
            renderer.detachWindowBlocking()
        }
    }

    private fun buildUi() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        surfaceView = SurfaceView(this)
        surfaceView.holder.addCallback(surfaceCallback)
        root.addView(surfaceView, flp(match, match))
        installGestures()

        gridView = GridView(this)
        gridView.visibility = if (optGrid) View.VISIBLE else View.GONE
        root.addView(gridView, flp(match, match))
        focusRing = FocusRingView(this)
        root.addView(focusRing, flp(match, match))

        // верхняя панель
        topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6))
        topBar.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(170, 0, 0, 0), Color.TRANSPARENT)
        )
        torchBtn = IconView(this, IconView.TORCH)
        torchBtn.setOnClickListener { toggleTorch() }
        settingsBtn = IconView(this, IconView.SETTINGS)
        settingsBtn.setOnClickListener { showSettings() }
        val titleBox = LinearLayout(this)
        titleBox.orientation = LinearLayout.VERTICAL
        titleBox.gravity = Gravity.CENTER_HORIZONTAL
        nameText = Ui.text(this, "", 15f, Color.WHITE, true)
        nameText.maxLines = 1
        nameText.ellipsize = TextUtils.TruncateAt.END
        nameText.gravity = Gravity.CENTER
        infoText = Ui.text(this, "", 11f, Ui.DIM)
        infoText.maxLines = 1
        infoText.gravity = Gravity.CENTER
        titleBox.addView(nameText, llp(wrap, wrap))
        titleBox.addView(infoText, llp(wrap, wrap))
        topBar.addView(torchBtn, llp(Ui.dp(46), Ui.dp(46)))
        topBar.addView(titleBox, llp(0, wrap, 1f))
        topBar.addView(settingsBtn, llp(Ui.dp(46), Ui.dp(46)))
        root.addView(topBar, flp(match, wrap, Gravity.TOP))

        recText = Ui.text(this, "", 15f, Color.rgb(255, 70, 70), true)
        recText.visibility = View.GONE
        recText.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(4))
        recText.background = Ui.rounded(Color.argb(170, 0, 0, 0), 14f)
        root.addView(recText, flp(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        toastText = Ui.text(this, "", 13f, Color.WHITE, true)
        toastText.alpha = 0f
        toastText.gravity = Gravity.CENTER
        toastText.setPadding(Ui.dp(14), Ui.dp(7), Ui.dp(14), Ui.dp(7))
        toastText.background = Ui.rounded(Color.argb(190, 0, 0, 0), 16f)
        root.addView(toastText, flp(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        // нижняя часть
        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL

        val zoomRow = FrameLayout(this)
        zoomPill = Ui.text(this, "1.0×", 13f, Color.WHITE, true)
        zoomPill.setPadding(Ui.dp(14), Ui.dp(5), Ui.dp(14), Ui.dp(5))
        zoomPill.background = Ui.rounded(Color.argb(170, 0, 0, 0), 16f)
        zoomPill.setOnClickListener { cycleZoom() }
        zoomRow.addView(zoomPill, flp(wrap, wrap, Gravity.CENTER_HORIZONTAL))
        zoomRow.setPadding(0, 0, 0, Ui.dp(6))
        bottom.addView(zoomRow, llp(match, wrap))

        buildAdjustPanel()
        bottom.addView(adjustPanel, llp(match, wrap))

        val looks = LinearLayout(this)
        looks.orientation = LinearLayout.VERTICAL
        looks.setBackgroundColor(Ui.PANEL)
        val catScroll = HorizontalScrollView(this)
        catScroll.isHorizontalScrollBarEnabled = false
        catRow = LinearLayout(this)
        catRow.orientation = LinearLayout.HORIZONTAL
        catRow.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(2))
        catScroll.addView(catRow, ViewGroup.LayoutParams(wrap, wrap))
        looks.addView(catScroll, llp(match, wrap))
        cardScroll = HorizontalScrollView(this)
        cardScroll.isHorizontalScrollBarEnabled = false
        cardRow = LinearLayout(this)
        cardRow.orientation = LinearLayout.HORIZONTAL
        cardRow.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(6), Ui.dp(6))
        cardScroll.addView(cardRow, ViewGroup.LayoutParams(wrap, wrap))
        looks.addView(cardScroll, llp(match, wrap))
        bottom.addView(looks, llp(match, wrap))

        controls = LinearLayout(this)
        controls.orientation = LinearLayout.HORIZONTAL
        controls.gravity = Gravity.CENTER_VERTICAL
        controls.setBackgroundColor(Color.argb(235, 0, 0, 0))
        controls.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8))
        thumb = ImageView(this)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        thumb.background = Ui.rounded(Ui.CHIP, 10f)
        thumb.clipToOutline = true
        thumb.setOnClickListener { openLast() }
        modeBtn = IconView(this, IconView.PHOTO)
        modeBtn.setOnClickListener { toggleMode() }
        shutter = ShutterView(this)
        shutter.setOnClickListener { onShutter() }
        adjustBtn = IconView(this, IconView.SLIDERS)
        adjustBtn.setOnClickListener { showAdjust(adjustPanel.visibility != View.VISIBLE) }
        flipBtn = IconView(this, IconView.FLIP)
        flipBtn.setOnClickListener { flipCamera() }
        controls.addView(thumb, llp(Ui.dp(46), Ui.dp(46)))
        controls.addView(View(this), llp(0, 1, 1f))
        controls.addView(modeBtn, llp(Ui.dp(46), Ui.dp(46)))
        controls.addView(View(this), llp(0, 1, 1f))
        controls.addView(shutter, llp(Ui.dp(78), Ui.dp(78)))
        controls.addView(View(this), llp(0, 1, 1f))
        controls.addView(adjustBtn, llp(Ui.dp(46), Ui.dp(46)))
        controls.addView(View(this), llp(0, 1, 1f))
        controls.addView(flipBtn, llp(Ui.dp(46), Ui.dp(46)))
        bottom.addView(controls, llp(match, wrap))
        root.addView(bottom, flp(match, wrap, Gravity.BOTTOM))

        flashView = View(this)
        flashView.setBackgroundColor(Color.WHITE)
        flashView.alpha = 0f
        flashView.isClickable = false
        root.addView(flashView, flp(match, match))

        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            var top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bot = insets.systemWindowInsetBottom
            if (Build.VERSION.SDK_INT >= 28) {
                val cut = insets.displayCutout
                if (cut != null) top = max(top, cut.safeInsetTop)
            }
            topInset = top
            bottomInset = bot
            applyInsets()
            insets
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateViewArea() }

        buildCategories()
        buildCards()
        modeBtn.active = false
        torchBtn.active = false
    }

    private fun applyInsets() {
        topBar.setPadding(Ui.dp(8), topInset + Ui.dp(6), Ui.dp(8), Ui.dp(6))
        bottom.setPadding(0, 0, 0, 0)
        controls.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8) + bottomInset)
        val m1 = recText.layoutParams as FrameLayout.LayoutParams
        m1.topMargin = topInset + Ui.dp(58)
        recText.layoutParams = m1
        val m2 = toastText.layoutParams as FrameLayout.LayoutParams
        m2.topMargin = topInset + Ui.dp(92)
        toastText.layoutParams = m2
        updateViewArea()
    }

    /** Область видоискателя: от нижней границы верхней панели до верхней границы ряда кнопок. */
    private fun viewArea(): IntArray {
        val w = root.width
        val h = root.height
        val top = if (topBar.bottom > 0) topBar.bottom else topInset + Ui.dp(58)
        val controlsTop = if (controls.height > 0) bottom.top + controls.top else h - Ui.dp(120)
        return intArrayOf(0, top, w, max(top + 100, controlsTop - Ui.dp(4)))
    }

    private fun updateViewArea() {
        if (!::root.isInitialized || !::topBar.isInitialized || root.width == 0) return
        val a = viewArea()
        renderer.viewArea = a
        updateGrid()
    }

    private fun updateGrid() {
        val g = renderer.geometry ?: return
        val d = renderer.displayRotation
        val sideways = d % 180 != 0
        val rc = ViewportMath.contentRect(viewArea(), if (sideways) g.outH else g.outW, if (sideways) g.outW else g.outH)
        gridView.setRect(rc[0], rc[1], rc[2], rc[3])
    }

    private fun buildAdjustPanel() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        adjustPanel = LinearLayout(this)
        adjustPanel.orientation = LinearLayout.VERTICAL
        adjustPanel.background = Ui.roundedTop(Ui.PANEL, 18f)
        adjustPanel.visibility = View.GONE

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(8), 0)
        tabManual = Ui.text(this, "Ручные", 14f, Color.WHITE, true)
        tabMods = Ui.text(this, "Модули", 14f, Color.WHITE, true)
        tabManual.setPadding(Ui.dp(12), Ui.dp(5), Ui.dp(12), Ui.dp(5))
        tabMods.setPadding(Ui.dp(12), Ui.dp(5), Ui.dp(12), Ui.dp(5))
        tabManual.setOnClickListener { adjustTab = 0; rebuildRail() }
        tabMods.setOnClickListener { adjustTab = 1; rebuildRail() }
        val close = IconView(this, IconView.DOWN)
        close.setOnClickListener { showAdjust(false) }
        header.addView(tabManual, llp(wrap, wrap))
        header.addView(tabMods, llp(wrap, wrap))
        header.addView(View(this), llp(0, 1, 1f))
        header.addView(close, llp(Ui.dp(40), Ui.dp(34)))
        adjustPanel.addView(header, llp(match, wrap))

        rail = ParamRail(this) { applyLook() }
        adjustPanel.addView(rail, llp(match, wrap))
    }

    private fun styleTabs() {
        tabManual.background = if (adjustTab == 0) Ui.rounded(Ui.ACCENT, 14f) else Ui.rounded(Ui.CHIP, 14f)
        tabMods.background = if (adjustTab == 1) Ui.rounded(Ui.ACCENT, 14f) else Ui.rounded(Ui.CHIP, 14f)
        val lp = tabMods.layoutParams as LinearLayout.LayoutParams
        lp.leftMargin = Ui.dp(6)
        tabMods.layoutParams = lp
    }

    private fun showAdjust(show: Boolean) {
        adjustPanel.visibility = if (show) View.VISIBLE else View.GONE
        adjustBtn.active = show
        if (show) rail.refresh()
        root.post { updateViewArea() }
    }

    // ───────────────────────── категории и карточки ─────────────────────────

    private fun catTitles(): List<String> {
        val l = ArrayList<String>()
        for (c in Category.values()) l.add(c.title)
        l.add("Сцены")
        return l
    }

    private fun buildCategories() {
        catRow.removeAllViews()
        val titles = catTitles()
        for (i in titles.indices) {
            val t = Ui.text(this, titles[i], 13.5f, Color.WHITE, true)
            t.setPadding(Ui.dp(13), Ui.dp(6), Ui.dp(13), Ui.dp(6))
            t.background = if (i == catIndex) Ui.rounded(Ui.ACCENT, 15f) else Ui.rounded(Ui.CHIP, 15f)
            t.setOnClickListener {
                catIndex = i
                buildCategories()
                buildCards()
            }
            val lp = llp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(Ui.dp(3), 0, Ui.dp(3), 0)
            catRow.addView(t, lp)
        }
    }

    private fun buildCards() {
        cardRow.removeAllViews()
        cardMap.clear()
        sceneCards.clear()
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val cats = Category.values()
        if (catIndex < cats.size) {
            for (p in LookCatalog.byCategory(cats[catIndex])) {
                val card = LookCard(this, p.name, "", LutBuilder.swatch(p))
                card.setSelectedCard(p.id == profile.id)
                card.setOnClickListener { selectProfile(p, true) }
                val lp = llp(Ui.dp(98), wrap)
                lp.setMargins(Ui.dp(4), 0, Ui.dp(4), 0)
                cardRow.addView(card, lp)
                cardMap[p.id] = card
            }
        } else {
            val none = LookCard(this, "Без сцены", "сброс", null)
            none.setSelectedCard(activeScene == null)
            none.setOnClickListener { applyScene(null) }
            val lp0 = llp(Ui.dp(98), wrap)
            lp0.setMargins(Ui.dp(4), 0, Ui.dp(4), 0)
            cardRow.addView(none, lp0)
            sceneCards.add(none)
            for (s in LookCatalog.scenes) {
                val card = LookCard(this, s.name, "", null)
                card.setSelectedCard(activeScene?.id == s.id)
                card.setOnClickListener { applyScene(s) }
                val lp = llp(Ui.dp(98), wrap)
                lp.setMargins(Ui.dp(4), 0, Ui.dp(4), 0)
                cardRow.addView(card, lp)
                sceneCards.add(card)
            }
        }
    }

    private fun scrollToSelected() {
        val card = cardMap[profile.id] ?: return
        cardScroll.post { cardScroll.smoothScrollTo(max(0, card.left - Ui.dp(120)), 0) }
    }

    // ───────────────────────── выбор профиля / сцены ─────────────────────────

    private fun selectProfile(p: LookProfile, openAdjust: Boolean) {
        profile = p
        if (!manual.manualExposure) manual.iso = p.baseIso
        manual.shutterSmear = p.smear
        manual.soft = 0f
        manual.softRadial = 0f
        manual.contrast = 0f
        manual.blacks = 0f
        manual.amount = 1f
        savePrefs()
        if (catIndex != p.category.ordinal && catIndex < Category.values().size) {
            catIndex = p.category.ordinal
            buildCategories()
            buildCards()
        } else {
            for ((id, card) in cardMap) card.setSelectedCard(id == p.id)
        }
        scrollToSelected()
        applyLook()
        rebuildRail()
        showToast(p.name + if (p.info.isNotEmpty()) "\n" + p.info else "")
        if (openAdjust) showAdjust(true)
    }

    private fun stepProfile(dir: Int) {
        val list = LookCatalog.profiles
        val i = list.indexOfFirst { it.id == profile.id }
        val n = (i + dir + list.size) % list.size
        selectProfile(list[n], false)
    }

    private fun applyScene(s: Scene?) {
        activeScene = s
        mods.reset()
        if (s == null) {
            manual.ev = 0f
            manual.contrast = 0f
            manual.blacks = 0f
            manual.soft = 0f
            manual.wbK = 6500f
        } else {
            for ((m, v) in s.mods) mods[m] = v
            manual.ev = s.ev
            manual.contrast = s.contrast
            manual.blacks = s.blacks
            manual.soft = s.soft
            manual.wbK = s.wbK
        }
        for (i in sceneCards.indices) {
            val sc = if (i == 0) null else LookCatalog.scenes[i - 1]
            sceneCards[i].setSelectedCard(sc?.id == activeScene?.id)
        }
        applyLook()
        rebuildRail()
        showToast(s?.name ?: "Без сцены")
    }

    private fun resetAll() {
        manual.resetTo(profile)
        mods.reset()
        activeScene = null
        if (catIndex >= Category.values().size) buildCards()
        applyLook()
        rebuildRail()
        showToast("Сброс к параметрам профиля")
    }

    // ───────────────────────── параметры (рельса) ─────────────────────────

    private fun pct(v: Float): String = "${(v * 100f).roundToInt()}%"

    private fun fmtExp(ns: Long): String {
        if (ns <= 0L) return "—"
        val s = ns / 1_000_000_000.0
        return if (s >= 0.5) String.format(java.util.Locale.US, "%.1fs", s)
        else "1/" + (1.0 / s).roundToInt()
    }

    private fun manualParams(): List<Param> {
        val l = ArrayList<Param>()
        l.add(Param("EV", PKind.SLIDER, -3f, 3f, { manual.ev },
            { manual.ev = (it * 3f).roundToInt() / 3f },
            { String.format(java.util.Locale.US, "%+.1f EV", it) },
            { abs(manual.ev) > 0.05f }))
        l.add(Param("ISO", PKind.SLIDER, 0f, 1f,
            { (ln(max(manual.iso, 50f) / 50f) / ln(64f)).coerceIn(0f, 1f) },
            { manual.iso = ((50f * 64f.pow(it)) / 10f).roundToInt() * 10f },
            { "ISO " + manual.iso.roundToInt() + if (manual.manualExposure) " (сенсор)" else " (зерно)" }))
        val inf = camera.info
        if (manual.manualExposure && inf != null && inf.manualSensor) {
            l.add(Param("Tv", PKind.SLIDER, 0f, 1f,
                { (ln(max(manual.hwShutterNs.toFloat(), 500_000f) / 500_000f) / ln(500f)).coerceIn(0f, 1f) },
                { manual.hwShutterNs = (500_000.0 * 500.0.pow(it.toDouble())).toLong() },
                { fmtExp(manual.hwShutterNs) }))
        }
        l.add(Param("Выдержка", PKind.SLIDER, 0f, 1f, { manual.shutterSmear },
            { manual.shutterSmear = it },
            { if (it < 0.03f) "без смаза" else "смаз " + pct(it) },
            { manual.shutterSmear > 0.03f }))
        l.add(Param("Фокус", PKind.SLIDER, 0f, 1f, { manual.focus },
            { manual.autoFocus = false; manual.focus = it },
            { if (manual.autoFocus) "АФ" else pct(it) + " (ручной)" },
            { !manual.autoFocus }))
        l.add(Param("АФ", PKind.TOGGLE, 0f, 1f, { if (manual.autoFocus) 1f else 0f },
            { manual.autoFocus = it > 0.5f }))
        l.add(Param("WB", PKind.SLIDER, 2500f, 10000f, { manual.wbK },
            { manual.wbK = (it / 50f).roundToInt() * 50f },
            { if (abs(it - 6500f) < 60f) "6500K авто" else it.roundToInt().toString() + "K" },
            { abs(manual.wbK - 6500f) > 60f }))
        l.add(Param("Софт", PKind.SLIDER, 0f, 1f, { manual.soft },
            { manual.soft = it }, { pct(it) }, { manual.soft > 0.02f }))
        l.add(Param("Тилт", PKind.SLIDER, 0f, 1f, { manual.softRadial },
            { manual.softRadial = it }, { pct(it) + " (тап = центр)" }, { manual.softRadial > 0.02f }))
        l.add(Param("Контраст", PKind.SLIDER, -1f, 1f, { manual.contrast },
            { manual.contrast = it }, { String.format(java.util.Locale.US, "%+d%%", (it * 100f).roundToInt()) },
            { abs(manual.contrast) > 0.02f }))
        l.add(Param("Чёрные", PKind.SLIDER, -0.3f, 0.3f, { manual.blacks },
            { manual.blacks = it },
            { if (it < -0.01f) "приподнять " + pct(-it / 0.3f) else if (it > 0.01f) "зажать " + pct(it / 0.3f) else "по профилю" },
            { abs(manual.blacks) > 0.01f }))
        l.add(Param("Сила", PKind.SLIDER, 0f, 1.5f, { manual.amount },
            { manual.amount = it }, { pct(it) }, { abs(manual.amount - 1f) > 0.02f }))
        l.add(Param("M", PKind.TOGGLE, 0f, 1f, { if (manual.manualExposure) 1f else 0f },
            {
                val ok = camera.info?.manualSensor == true
                manual.manualExposure = it > 0.5f && ok
                if (it > 0.5f && !ok) showToast("Ручная экспозиция сенсора не поддерживается этой камерой")
                rebuildRail()
            }))
        l.add(Param("Сброс", PKind.ACTION, 0f, 1f, { 0f }, { resetAll() }))
        return l
    }

    private fun moduleParams(): List<Param> {
        val l = ArrayList<Param>()
        for (m in Mod.values()) {
            l.add(Param(m.title, PKind.SLIDER, 0f, 1f, { mods[m] }, { mods[m] = it }, { pct(it) }, { mods[m] > 0.01f }))
        }
        l.add(Param("Сброс модулей", PKind.ACTION, 0f, 1f, { 0f }, {
            mods.reset()
            activeScene = null
            if (catIndex >= Category.values().size) buildCards()
            applyLook()
            rebuildRail()
        }))
        return l
    }

    private fun rebuildRail() {
        styleTabs()
        rail.setParams(if (adjustTab == 0) manualParams() else moduleParams(), 0)
    }

    // ───────────────────────── применение параметров ─────────────────────────

    private fun applyLook() {
        val inf = camera.info
        val hwEv = if (manual.manualExposure && inf != null && inf.manualSensor) 0f else camera.hwEvFor(manual.ev)
        renderer.setParams(ParamBuilder.build(profile, mods, manual, hwEv, optOverlay))
        applyCamera()
        updateInfoText()
    }

    private fun applyCamera() {
        val inf = camera.info ?: return
        val s = CamSettings()
        s.video = videoMode
        s.evIndex = camera.evIndexFor(manual.ev)
        s.torch = torch
        s.zoom = zoom
        s.manualExposure = manual.manualExposure
        s.iso = manual.iso.roundToInt()
        s.exposureNs = manual.hwShutterNs
        s.manualFocus = !manual.autoFocus
        s.focusDiopter = manual.focus * inf.minFocusDiopter
        camera.update(s)
    }

    private fun updateInfoText() {
        nameText.text = profile.name + (activeScene?.let { " · " + it.name } ?: "")
        if (!optHud) {
            infoText.text = ""
            return
        }
        val iso = if (manual.manualExposure) manual.iso.roundToInt() else lastIso
        val exp = if (manual.manualExposure) manual.hwShutterNs else lastExpNs
        val sb = StringBuilder()
        sb.append("ISO ").append(if (iso > 0) iso.toString() else "—")
        sb.append(" · ").append(fmtExp(exp))
        sb.append(" · EV ").append(String.format(java.util.Locale.US, "%+.1f", manual.ev))
        if (lastFps > 0f) sb.append(" · ").append(lastFps.roundToInt()).append(" fps")
        if (perfLevel > 0) sb.append(" · eco")
        infoText.text = sb.toString()
    }

    private fun showToast(msg: String) {
        toastText.text = msg
        toastText.animate().cancel()
        toastText.alpha = 1f
        toastText.animate().alpha(0f).setStartDelay(1500).setDuration(500).start()
    }

    // ───────────────────────── жесты на видоискателе ─────────────────────────

    private fun installGestures() {
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                onTapViewfinder(e.x, e.y)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > Ui.dp(110) && abs(vx) > 800f && abs(dx) > 1.6f * abs(dy)) {
                    stepProfile(if (dx < 0f) 1 else -1)
                    return true
                }
                return false
            }
        })
        val sd = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                setZoom(zoom * d.scaleFactor)
                return true
            }
        })
        surfaceView.setOnTouchListener { _, ev ->
            sd.onTouchEvent(ev)
            if (!sd.isInProgress) gd.onTouchEvent(ev)
            true
        }
    }

    private fun onTapViewfinder(x: Float, y: Float) {
        val g = renderer.geometry ?: return
        val d = renderer.displayRotation
        val sideways = d % 180 != 0
        val cw = if (sideways) g.outH else g.outW
        val ch = if (sideways) g.outW else g.outH
        val rc = ViewportMath.contentRect(viewArea(), cw, ch)
        if (x < rc[0] || x > rc[0] + rc[2] || y < rc[1] || y > rc[1] + rc[3]) return
        val sx = (x - rc[0]) / rc[2]
        val sy = 1f - (y - rc[1]) / rc[3]
        val u: Float
        val v: Float
        when (d) {
            90 -> { u = sy; v = 1f - sx }
            180 -> { u = 1f - sx; v = 1f - sy }
            270 -> { u = 1f - sy; v = sx }
            else -> { u = sx; v = sy }
        }
        val q = g.outputToStream(u, v)
        manual.autoFocus = true
        manual.softCx = u
        manual.softCy = v
        focusRing.show(x, y)
        applyLook()
        camera.focusAtStream(q[0], q[1])
        rail.refresh()
    }

    private fun setZoom(z: Float) {
        val maxZ = camera.info?.maxZoom ?: 1f
        zoom = z.coerceIn(1f, max(1f, maxZ))
        zoomPill.text = String.format(java.util.Locale.US, "%.1f×", zoom)
        applyCamera()
    }

    private fun cycleZoom() {
        val maxZ = camera.info?.maxZoom ?: 1f
        val steps = floatArrayOf(1f, 2f, 3f, 5f)
        var next = 1f
        for (s in steps) {
            if (s > zoom + 0.05f && s <= maxZ) {
                next = s
                break
            }
        }
        setZoom(next)
    }

    // ───────────────────────── кнопки ─────────────────────────

    private fun toggleTorch() {
        val inf = camera.info
        if (inf == null || !inf.hasFlash) {
            showToast("У этой камеры нет вспышки")
            return
        }
        torch = !torch
        torchBtn.active = torch
        applyCamera()
    }

    private fun flipCamera() {
        if (recording) return
        front = !front
        zoom = 1f
        zoomPill.text = "1.0×"
        torch = false
        torchBtn.active = false
        savePrefs()
        reopenCamera()
    }

    private fun toggleMode() {
        if (recording) return
        videoMode = !videoMode
        shutter.video = videoMode
        modeBtn.active = videoMode
        showToast(if (videoMode) "Видео" else "Фото")
        reopenCamera()
    }

    private fun onShutter() {
        shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (videoMode) {
            if (recording) stopRecording() else startRecording()
        } else {
            flashView.alpha = 0.55f
            flashView.animate().alpha(0f).setDuration(180).start()
            renderer.takePhoto()
            if (optRaw && camera.rawActive) {
                val tag = profile.id
                val rot = renderer.geometry?.shapeRotation ?: 0
                camera.captureRaw(rot) { f ->
                    if (f != null) {
                        io.execute {
                            MediaSaver.saveRaw(this, f, tag)
                        }
                    }
                }
            }
        }
    }

    private fun rotateIcons() {
        val t = -deviceRot.toFloat()
        Ui.rotateTo(torchBtn, t)
        Ui.rotateTo(settingsBtn, t)
        Ui.rotateTo(modeBtn, t)
        Ui.rotateTo(adjustBtn, t)
        Ui.rotateTo(flipBtn, t)
        Ui.rotateTo(thumb, t)
        Ui.rotateTo(zoomPill, t)
    }

    // ───────────────────────── запись видео ─────────────────────────

    private fun startRecording() {
        val g = renderer.geometry
        if (g == null) {
            showToast("Камера ещё не готова")
            return
        }
        val enc = VideoRecorder.pickEncoderSize(g.outW, g.outH)
        val bitrate = (enc[0].toLong() * enc[1] * 30L * 0.18).toLong().coerceIn(6_000_000L, 24_000_000L).toInt()
        val file = File(cacheDir, "rec_" + System.currentTimeMillis() + ".mp4")
        val withAudio = hasPerm(Manifest.permission.RECORD_AUDIO)
        val rec: VideoRecorder = try {
            VideoRecorder(enc[0], enc[1], 30, bitrate, withAudio, file)
        } catch (t: Throwable) {
            showToast("Не удалось запустить кодек: " + t.message)
            return
        }
        renderer.startRecording(rec)
        recording = true
        recStartMs = SystemClock.elapsedRealtime()
        shutter.recording = true
        recText.visibility = View.VISIBLE
        modeBtn.alpha = 0.35f
        flipBtn.alpha = 0.35f
        tickRecTimer()
        if (!withAudio) showToast("Запись без звука: нет доступа к микрофону")
    }

    private fun stopRecording() {
        recording = false
        shutter.recording = false
        recText.visibility = View.GONE
        modeBtn.alpha = 1f
        flipBtn.alpha = 1f
        renderer.stopRecording()
        showToast("Сохраняю видео…")
    }

    private fun tickRecTimer() {
        if (!recording) return
        val ms = SystemClock.elapsedRealtime() - recStartMs
        val s = ms / 1000
        val blink = (ms / 500) % 2 == 0L
        recText.text = (if (blink) "● " else "○ ") + String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60)
        recText.postDelayed({ tickRecTimer() }, 250)
    }

    // ───────────────────────── настройки приложения ─────────────────────────

    private fun showSettings() {
        val items = arrayOf(
            "Фото в PNG (иначе JPEG)",
            "Видео 1080p (иначе 720p)",
            "HQ-фото: до 13 МП (тяжелее для GPU)",
            "Показывать ISO / выдержку / FPS",
            "Сетка 3×3",
            "Дата и таймкод камеры на кадре",
            "RAW (DNG) рядом с фото, если камера умеет"
        )
        val checked = booleanArrayOf(optPng, optHd, optHq, optHud, optGrid, optOverlay, optRaw)
        val oldHd = optHd
        val oldHq = optHq
        val oldRaw = optRaw
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Настройки UltraCam")
            .setMultiChoiceItems(items, checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("Готово") { _, _ ->
                optPng = checked[0]
                optHd = checked[1]
                optHq = checked[2]
                optHud = checked[3]
                optGrid = checked[4]
                optOverlay = checked[5]
                optRaw = checked[6]
                savePrefs()
                gridView.visibility = if (optGrid) View.VISIBLE else View.GONE
                applyLook()
                if (oldHd != optHd || oldHq != optHq || oldRaw != optRaw) reopenCamera()
            }
            .setNegativeButton("Отмена", null)
            .setNeutralButton("Поворот кадра: ${rotFix}°") { _, _ ->
                // запасной ручной вариант, если на конкретном телефоне кадр всё равно боком
                rotFix = (rotFix + 90) % 360
                renderer.setRotationFix(rotFix)
                savePrefs()
                android.widget.Toast.makeText(this, "Поворот кадра: ${rotFix}°", android.widget.Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun openLast() {
        val u = lastUri ?: return
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, if (lastIsVideo) "video/*" else "image/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (t: Throwable) {
            showToast("Нет приложения для просмотра")
        }
    }

    // ───────────────────────── колбэки GlRenderer ─────────────────────────

    override fun onInputReady(surface: android.view.Surface, camW: Int, camH: Int) {
        camera.startSession(surface, camW, camH, videoMode, optRaw && !videoMode)
    }

    override fun onGeometry(g: Geometry) {
        runOnUiThread { updateGrid() }
    }

    override fun onStats(fps: Float, renderMs: Float, perfLevel: Int) {
        runOnUiThread {
            lastFps = fps
            this.perfLevel = perfLevel
            updateInfoText()
        }
    }

    override fun onError(msg: String) {
        runOnUiThread { showError(msg) }
    }

    override fun onPhoto(bmp: Bitmap) {
        val tag = profile.id
        val png = optPng
        io.execute {
            val uri = MediaSaver.savePhoto(this, bmp, png, 95, tag)
            val small = Bitmap.createScaledBitmap(bmp, 160, max(1, 160 * bmp.height / max(1, bmp.width)), true)
            bmp.recycle()
            runOnUiThread {
                if (uri != null) {
                    lastUri = uri
                    lastIsVideo = false
                    thumb.setImageBitmap(small)
                    showToast("Фото сохранено")
                } else {
                    showToast("Не удалось сохранить фото")
                }
            }
        }
    }

    override fun onRecordingFinished(file: File?) {
        val tag = profile.id
        io.execute {
            if (file == null) {
                runOnUiThread { showToast("Видео не записано") }
            } else {
                @Suppress("DEPRECATION")
                val th = try {
                    android.media.ThumbnailUtils.createVideoThumbnail(
                        file.absolutePath, android.provider.MediaStore.Video.Thumbnails.MINI_KIND
                    )
                } catch (t: Throwable) {
                    null
                }
                val uri = MediaSaver.saveVideo(this, file, tag)
                runOnUiThread {
                    if (uri != null) {
                        lastUri = uri
                        lastIsVideo = true
                        if (th != null) thumb.setImageBitmap(th)
                        showToast("Видео сохранено")
                    } else {
                        showToast("Не удалось сохранить видео")
                    }
                }
            }
        }
    }

    // ───────────────────────── колбэки камеры ─────────────────────────

    override fun onCameraReady(info: CameraInfo) {
        runOnUiThread {
            val size = camera.chooseStreamSize(videoMode, optHq, if (optHd) 1920 else 1280)
            if (!info.manualSensor) manual.manualExposure = false
            zoom = zoom.coerceIn(1f, max(1f, info.maxZoom))
            renderer.configureInput(
                size.width, size.height, info.sensorOrientation, info.front,
                info.timestampRealtime, if (videoMode) 1920 else 4096
            )
        }
    }

    override fun onSessionStarted() {
        runOnUiThread {
            applyLook()
            rebuildRail()
            if (optRaw && !videoMode && !camera.rawActive) {
                showToast("RAW недоступен на этой камере — снимаю только обработанное фото")
            }
        }
    }

    override fun onCameraError(msg: String) {
        runOnUiThread { showError(msg) }
    }

    override fun onRotateAndCrop(deg: Int) {
        renderer.setRotateAndCrop(deg)
    }

    override fun onCaptureInfo(iso: Int, exposureNs: Long, afState: Int) {
        runOnUiThread {
            lastIso = iso
            lastExpNs = exposureNs
        }
    }

    private fun showError(msg: String) {
        val fatal = msg.startsWith("Шейдер") || msg.startsWith("GL:") || msg.startsWith("Ошибка инициализации")
        if (fatal && !errorShown && !isFinishing) {
            errorShown = true
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Ошибка графики")
                .setMessage(msg)
                .setPositiveButton("OK") { _, _ -> errorShown = false }
                .setOnCancelListener { errorShown = false }
                .show()
        } else if (!fatal) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }
}

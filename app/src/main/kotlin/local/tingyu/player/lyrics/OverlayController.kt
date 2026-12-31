package local.tingyu.player.lyrics

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import local.tingyu.player.AppContainer
import local.tingyu.player.db.SettingEntity

data class OverlaySettings(
    val enabled: Boolean = false, val locked: Boolean = false,
    val x: Int = 24, val y: Int = 320, val opacity: Int = 90, val color: Int = Color.WHITE,
)

class OverlayController(private val app: AppContainer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val desk = LockScreenLyrics(app)
    private val ops = app.getSystemService(AppOpsManager::class.java)
    private val watch = AppOpsManager.OnOpChangedListener { _, _ ->
        app.mainExecutor.execute {
            if (!Settings.canDrawOverlays(app)) disable()
        }
    }
    private val context by lazy {
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        app.createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }
    private val windows by lazy { context.getSystemService(WindowManager::class.java) }
    private val density get() = context.resources.displayMetrics.density
    private val params = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
        LayoutParams.TYPE_APPLICATION_OVERLAY, LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
    }
    private var root: LinearLayout? = null
    private var text: TextView? = null
    @Volatile var windowAttached = false
        private set
    private var applied: OverlaySettings? = null
    private var last: Pair<String,Int>? = null
    private val repository by lazy { LyricsRepository(app.database, app.metadata) }
    private var reader: Job? = null
    private var key: String? = null
    private var timeline = LyricsTimeline(emptyList())
    private var offset = 0L
    private var clock: (() -> Pair<String?, Long>)? = null
    private val mutable = MutableStateFlow(OverlaySettings())
    val settings = mutable.asStateFlow()
    private var startup = scope.launch {
        val stored = app.database.settings().observe("overlay").first()
        val value = runCatching { Gson().fromJson(stored?.valueJson, OverlaySettings::class.java) }.getOrNull()
        if (value != null) mutable.value = value
        refresh()
    }

    fun save(value: OverlaySettings) {
        startup.cancel()
        mutable.value = value
        scope.launch { app.database.settings().put(SettingEntity("overlay", Gson().toJson(value), true)) }
        refresh()
    }

    fun bind(clock: (() -> Pair<String?, Long>)?) {
        this.clock = clock
        refresh()
    }

    private fun disable() {
        dismiss()
        if (settings.value.enabled) save(settings.value.copy(enabled = false))
    }

    private fun read(id: String?) {
        if (key == id) return
        reader?.cancel()
        key = id
        timeline = LyricsTimeline(emptyList())
        offset = 0L
        if (id == null) return
        reader = scope.launch {
            app.database.metadata().observeFile(id)
                .distinctUntilChanged().collectLatest { file ->
                    timeline = LyricsTimeline(emptyList())
                    if (file != null) combine(repository.observe(file), repository.offset(id)) { lyrics, ms ->
                        lyrics to ms
                    }.catch { emit(LyricsTimeline(emptyList()) to 0L) }.collect { (lyrics, ms) ->
                        timeline = lyrics
                        offset = ms
                        refresh()
                    }
                    else refresh()
                }
        }
    }

    fun refresh() {
        val s = settings.value
        val current = clock?.invoke()
        if (!s.enabled || current?.first == null) {
            read(null)
            dismiss()
            return
        }
        if (!Settings.canDrawOverlays(app)) return disable()
        if (!desk.canDrawDesktop) return dismiss()
        read(current.first)
        render(timeline.frame(current.second,offset), s)
    }

    fun render(frame: LyricsFrame, settings: OverlaySettings) {
        val line = timeline.lines.getOrNull(if (timeline.timed) frame.index else 0)
        val content = line?.text ?: if (timeline.lines.isEmpty()) "暂无歌词" else "♪"
        try {
            if (applied != settings) {
                dismiss()
                attach(settings)
            }
            val next = content to frame.highlight
            if (last != next) {
                last = next
                text?.text = SpannableString(content).apply {
                    if (frame.highlight > 0) setSpan(ForegroundColorSpan(Color.rgb(255,210,100)),
                        0, minOf(length,frame.highlight), 0)
                }
            }
        } catch (_: RuntimeException) { disable() }
    }

    private fun place(x: Int, y: Int) {
        val bounds = windows.currentWindowMetrics.bounds
        params.x = x.coerceIn(0, (bounds.width() - (root?.width ?: 0)).coerceAtLeast(0))
        params.y = y.coerceIn(0, (bounds.height() - (root?.height ?: 0)).coerceAtLeast(0))
        root?.let { windows.updateViewLayout(it,params) }
    }

    fun move(x: Int, y: Int) {
        if (settings.value.locked || root == null) return
        place(x,y)
        save(settings.value.copy(x = params.x,y = params.y))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach(s: OverlaySettings) {
        val panel = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(17,33,55))
                cornerRadius = density * 18
            }
        }
        val label = TextView(context).apply {
            setTextColor(s.color)
            textSize = 18f
            gravity = Gravity.CENTER
            maxLines = 3
            val pad = (density * 12).toInt()
            setPadding(pad,pad,pad,pad)
            var dx = 0
            var dy = 0
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        dx = params.x - e.rawX.toInt()
                        dy = params.y - e.rawY.toInt()
                    }
                    MotionEvent.ACTION_MOVE -> place(dx + e.rawX.toInt(),dy + e.rawY.toInt())
                    MotionEvent.ACTION_UP -> move(params.x,params.y)
                }
                true
            }
        }
        panel.addView(label, LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        if (!s.locked) panel.addView(Button(context).apply {
            text = "关闭"
            setOnClickListener { disable() }
        })
        params.width = minOf((360*density).toInt(),windows.currentWindowMetrics.bounds.width()*9/10)
        params.flags = LayoutParams.FLAG_NOT_FOCUSABLE or if (s.locked) LayoutParams.FLAG_NOT_TOUCHABLE else 0
        params.alpha = minOf(s.opacity / 100f, if (s.locked) .75f else 1f)
        place(s.x, s.y)
        windows.addView(panel,params)
        root = panel
        text = label
        windowAttached = true
        applied = s
        ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,app.packageName,watch)
    }

    fun dismiss() {
        root?.let {
            ops.stopWatchingMode(watch)
            runCatching { windows.removeViewImmediate(it) }
        }
        root = null
        text = null
        applied = null
        last = null
        windowAttached = false
    }
}

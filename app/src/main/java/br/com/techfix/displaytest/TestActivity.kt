package br.com.techfix.displaytest

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.view.Choreographer
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

/** Tela de bancada: cor sólida em tela cheia, brilho máximo, tela ligada, registro de toques. */
class TestActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var id: String
    private lateinit var colorView: View
    private lateinit var strip: TextView
    private lateinit var pauseView: LinearLayout
    private lateinit var pauseInfo: TextView

    private val buffer = ArrayList<String>()
    private var validMs = 0L
    private var durMs = Cfg.DURACAO_MS // 0 = infinito
    private var last = 0L
    private var lastCheckpoint = 0L
    private var lastTemp = 0L
    private var charging: Boolean? = null
    private var disconnectedAt = 0L
    private var resumed = false
    private var finished = false
    private var curColor = 0xFF000000.toInt()
    private var touchCount = 0
    private var lastMoveLog = 0L
    private var exitMode = false
    private var stripHideAt = 0L
    private var temp = Float.NaN
    private var needCharger = true
    private var sizeLogged = false
    private var pct = -1
    private var lowWarned = false
    private var lastVib = 0L
    // gesto L / traço em andamento
    private val stroke = ArrayList<Float>()
    private val pending = ArrayList<String>()
    private var pendingDowns = 0
    private var strokeMulti = false
    private var strokeActive = false
    private var strokeAlerted = false
    private var exitDialog: AlertDialog? = null
    private val holdAlert = Runnable {
        if (strokeActive && !strokeAlerted) { strokeAlerted = true; alertar(System.currentTimeMillis()) }
    }
    private var beep: AudioTrack? = null
    private var prevAlarmVol = -1

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = onBattery(i)
    }

    private val ticker = object : Runnable {
        override fun run() { step(); h.postDelayed(this, 250) }
    }

    private val exitRunnable = Runnable { confirmExit() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            screenBrightness = 1f // 100% apenas para esta janela; o sistema restaura ao sair
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        pedirTaxaMaxima()

        val resumeId = intent.getStringExtra("resume")
        if (resumeId != null) {
            id = resumeId
            val old = Store.load(this, id)
            validMs = old.validMs
            durMs = old.durationMs
            needCharger = !old.noCharger
            buffer.add("N|${System.currentTimeMillis()}|Sessão retomada pelo técnico")
        } else {
            id = Store.newId()
            val model = (Build.MANUFACTURER + " " + Build.MODEL).replace("|", " ")
            buffer.add("S|${id}|$model|${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            durMs = intent.getLongExtra("dur", Cfg.DURACAO_MS)
            buffer.add("D|${System.currentTimeMillis()}|$durMs")
            needCharger = !intent.getBooleanExtra("nocharger", false)
            if (!needCharger) {
                buffer.add("M|${System.currentTimeMillis()}|1")
                buffer.add("N|${System.currentTimeMillis()}|Teste iniciado SEM carregador, com autorização do técnico (risco de desligar por bateria descarregada)")
            }
        }
        buffer.add("V|${System.currentTimeMillis()}|$validMs")

        val root = FrameLayout(this)
        colorView = object : View(this) {
            override fun onTouchEvent(e: MotionEvent): Boolean { handleTouch(e); return true }
        }
        root.addView(colorView, FrameLayout.LayoutParams(-1, -1))

        strip = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#B3000000")); textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10)); visibility = View.GONE
        }
        root.addView(strip, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        pauseView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK)
            setPadding(dp(24), dp(24), dp(24), dp(24)); visibility = View.GONE
            addView(text("TESTE PAUSADO — CARREGADOR DESCONECTADO", 24f, Color.parseColor("#FF3B30"), true))
            pauseInfo = text("", 18f).apply { setPadding(0, dp(24), 0, dp(24)) }
            addView(pauseInfo)
            addView(text("Reconecte o carregador para continuar", 20f, Color.WHITE, true))
            addView(button("ENCERRAR TESTE", Color.parseColor("#333333")).apply {
                setOnClickListener { confirmExit() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(32) })
        }
        root.addView(pauseView, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        hideSystemBars()

        // Voltar não encerra o teste (encerramento só pela ação deliberada do técnico).
        if (Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { }

        showStrip(8000)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* ignorado durante o teste */ }

    override fun onResume() {
        super.onResume()
        resumed = true
        last = SystemClock.elapsedRealtime()
        if (lastCheckpoint == 0L) lastCheckpoint = last
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i = if (Build.VERSION.SDK_INT >= 33) registerReceiver(battery, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(battery, f)
        onBattery(i)
        if (wasPaused) {
            wasPaused = false
            buffer.add("N|${System.currentTimeMillis()}|Aplicativo voltou ao primeiro plano")
        }
        h.removeCallbacks(ticker); h.post(ticker)
        startFrames()
    }

    private var wasPaused = false

    override fun onPause() {
        super.onPause()
        if (!finished) {
            step()
            resumed = false
            wasPaused = true
            buffer.add("N|${System.currentTimeMillis()}|Aplicativo saiu do primeiro plano ou tela bloqueada (tempo não contado)")
            flush()
        }
        h.removeCallbacks(ticker); stopFrames()
        try { unregisterReceiver(battery) } catch (_: Exception) { }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // ---------- Lógica ----------

    private fun running() = resumed && !finished && (charging == true || !needCharger)

    private fun step() {
        val now = SystemClock.elapsedRealtime()
        if (running()) validMs += now - last
        last = now

        if (durMs > 0 && validMs >= durMs) { end("completed"); return }


        if (strip.visibility == View.VISIBLE) {
            if (stripHideAt in 1 until now && !exitMode) strip.visibility = View.GONE else updateStrip()
        }
        if (charging == false && needCharger) pauseInfo.text = pauseText()

        if (now - lastCheckpoint >= 5000) {
            lastCheckpoint = now
            buffer.add("V|${System.currentTimeMillis()}|$validMs")
            flush()
        }
        if (!sizeLogged && colorView.width > 0) {
            sizeLogged = true
            buffer.add("W|${System.currentTimeMillis()}|${colorView.width}|${colorView.height}")
        }
        if (now - lastTemp >= 60_000) {
            lastTemp = now
            if (!temp.isNaN()) buffer.add("B|${System.currentTimeMillis()}|$temp")
            if (pct >= 0) buffer.add("L|${System.currentTimeMillis()}|$pct")
        }
        if (!needCharger && pct in 0..15 && charging != true && !lowWarned) {
            lowWarned = true
            buffer.add("N|${System.currentTimeMillis()}|Bateria baixa ($pct%) em teste sem carregador: o aparelho pode desligar a qualquer momento")
            flush()
        }
    }

    private fun onBattery(i: Intent?) {
        temp = Store.tempC(i)
        pct = Store.percent(i)
        val now = Store.plugged(i)
        if (charging != now) {
            charging = now
            buffer.add("C|${System.currentTimeMillis()}|${if (now) 1 else 0}")
            if (!now) disconnectedAt = System.currentTimeMillis()
            last = SystemClock.elapsedRealtime()
            pauseView.visibility = if (now || !needCharger) View.GONE else View.VISIBLE
            pauseInfo.text = pauseText()
            flush()
        }
    }

    private fun pauseText() =
        "Tempo válido acumulado: ${Store.fmtDur(validMs)}\nDesconectado às ${Store.fmtDate(disconnectedAt)}"

    private fun hexCor() = "#" + "%06X".format(curColor and 0xFFFFFF)

    /** Tempo válido "ao vivo" (inclui o que passou desde o último tick), para o degradê ficar suave. */
    private fun liveValid(): Long = validMs + (if (running()) SystemClock.elapsedRealtime() - last else 0L)

    // Pisca preto/branco que acompanha o alerta de toque fantasma.
    private var flashStart = 0L

    private var flashFrame = 0

    /** Durante o pisca, troca preto/branco A CADA QUADRO da tela (velocidade máxima que o aparelho permite). */
    private fun atualizarCor() {
        val el = SystemClock.elapsedRealtime() - flashStart
        curColor = if (flashStart != 0L && el in 0 until Cfg.FLASH_MS) {
            flashFrame++
            if (flashFrame % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        } else Cfg.corEm(liveValid())
        colorView.setBackgroundColor(curColor)
    }

    // Atualização da cor a cada quadro da tela (60/90/120 Hz, conforme o aparelho permitir).
    private var frames = 0
    private var fps = 0
    private var fpsStamp = 0L
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            atualizarCor()
            frames++
            val now = SystemClock.elapsedRealtime()
            if (fpsStamp == 0L) fpsStamp = now
            if (now - fpsStamp >= 1000) { fps = (frames * 1000f / (now - fpsStamp)).toInt(); frames = 0; fpsStamp = now }
            if (resumed && !finished) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun startFrames() { stopFrames(); fpsStamp = 0L; frames = 0; Choreographer.getInstance().postFrameCallback(frameCb) }
    private fun stopFrames() { Choreographer.getInstance().removeFrameCallback(frameCb) }

    /** Pede ao sistema o modo de tela com a maior taxa de atualização (mesma resolução). */
    @Suppress("DEPRECATION")
    private fun pedirTaxaMaxima() {
        try {
            val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = best.modeId
                preferredRefreshRate = best.refreshRate
            }
        } catch (_: Exception) { }
    }

    @Suppress("DEPRECATION")
    private fun telaHz(): Int = try { windowManager.defaultDisplay.refreshRate.toInt() } catch (_: Exception) { 0 }

    private fun updateStrip() {
        val rest = if (durMs == 0L) "infinito" else Store.fmtDur((durMs - validMs).coerceAtLeast(0))
        val estado = when { finished -> "encerrado"; charging != true && needCharger -> "PAUSADO"; charging != true -> "em execução (sem carregador)"; else -> "em execução" }
        strip.text = "Decorrido ${Store.fmtDur(validMs)}  |  Restante $rest\n" +
            "Cor: ${hexCor()}  |  Carregador: ${if (charging == true) "conectado" else "desconectado"}  |  Bateria: ${if (pct >= 0) "$pct%" else "?"}\n" +
            "Estado: $estado  |  Toques registrados: $touchCount\n" +
            "Cor atualizada a $fps quadros/s (tela a ${telaHz()} Hz)\n" +
            "Para encerrar: desenhe um L na tela" +
            (if (exitMode) "\n\nSegure para encerrar o teste..." else "")
    }

    private fun showStrip(ms: Long) {
        strip.visibility = View.VISIBLE
        stripHideAt = SystemClock.elapsedRealtime() + ms
        updateStrip()
    }

    private fun flush() {
        if (buffer.isEmpty()) return
        val copy = ArrayList(buffer); buffer.clear()
        Store.append(this, id, copy)
    }

    private fun end(state: String) {
        if (finished) return
        finished = true
        buffer.add("V|${System.currentTimeMillis()}|$validMs")
        buffer.add("E|${System.currentTimeMillis()}|$state")
        flush()
        h.removeCallbacks(ticker); stopFrames()
        startActivity(Intent(this, ResultActivity::class.java).putExtra("id", id))
        finish()
    }

    /**
     * Confirmação de encerramento. Se veio do gesto L (fromL), fecha sozinha em 10 s e o teste continua;
     * nesse caso, sem confirmação, o traço do L é registrado como toque (pode ser toque fantasma).
     */
    private fun confirmExit(saved: List<String> = emptyList(), downs: Int = 0, fromL: Boolean = false) {
        if (finished || exitDialog?.isShowing == true) return
        var ok = false
        val msg = (if (fromL) "Foi detectado o gesto de encerramento (L).\n\nToque em OK para finalizar o teste. " +
            "Sem resposta em ${Cfg.L_CONFIRMA_MS / 1000} segundos, esta janela fecha e o teste continua.\n\n" else "") +
            "A sessão será salva como interrompida (${Store.fmtDur(validMs)} válidos)."
        val d = AlertDialog.Builder(this).setTitle("Finalizar o teste?").setMessage(msg)
            .setPositiveButton("OK") { _, _ -> ok = true }
            .setNegativeButton("Continuar teste", null).create()
        val closer = Runnable { if (d.isShowing) d.dismiss() }
        d.setOnDismissListener {
            h.removeCallbacks(closer)
            exitDialog = null
            if (finished) return@setOnDismissListener
            if (ok) {
                if (fromL) buffer.add("N|${System.currentTimeMillis()}|Teste encerrado pelo gesto L, confirmado pelo técnico (traço não registrado como toque)")
                end("user")
            } else {
                hideSystemBars()
                if (fromL) {
                    val now = System.currentTimeMillis()
                    buffer.addAll(saved); touchCount += downs
                    buffer.add("N|$now|Gesto L detectado e NÃO confirmado: registrado como toque (possível toque fantasma)")
                    if (downs > 0) alertar(now)
                }
            }
        }
        exitDialog = d
        d.show()
        if (fromL) h.postDelayed(closer, Cfg.L_CONFIRMA_MS)
    }

    // ---------- Toque ----------

    /** Zona de saída: canto superior esquerdo. Segurar 3 s abre a confirmação. Toques nela não são registrados. */
    private fun inExitZone(e: MotionEvent) = e.x < colorView.width * 0.25f && e.y < colorView.height * 0.15f

    /**
     * Cada traço (do primeiro dedo até soltar) fica pendente até terminar:
     *  - se for um "L" (desce e vai para a direita, sem soltar o dedo) => encerra o teste e o traço NÃO entra no relatório;
     *  - senão => é gravado no relatório e dispara o alerta (som/vibração).
     */
    private fun handleTouch(e: MotionEvent) {
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_DOWN) {
            stroke.clear(); pending.clear(); pendingDowns = 0
            strokeMulti = false; strokeAlerted = false; strokeActive = true
            if (inExitZone(e)) {
                exitMode = true
                showStrip(Long.MAX_VALUE / 2)
                h.postDelayed(exitRunnable, 3000)
            } else if (running()) h.postDelayed(holdAlert, 2500)
        }
        if (a == MotionEvent.ACTION_POINTER_DOWN) strokeMulti = true
        if (!strokeActive) return

        if (!strokeMulti) {
            if (a == MotionEvent.ACTION_MOVE)
                for (k in 0 until e.historySize) { stroke.add(e.getHistoricalX(0, k)); stroke.add(e.getHistoricalY(0, k)) }
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
                stroke.add(e.getX(0)); stroke.add(e.getY(0))
            }
        }

        if (a == MotionEvent.ACTION_UP && !strokeMulti && isL()) {
            // L detectado: pede confirmação. O traço fica guardado e só é descartado se o técnico confirmar.
            val saved = ArrayList(pending); val downs = pendingDowns
            pending.clear(); pendingDowns = 0; strokeActive = false
            h.removeCallbacks(holdAlert); h.removeCallbacks(exitRunnable)
            if (exitMode) { exitMode = false; showStrip(3000) }
            confirmExit(saved, downs, true)
            return
        }

        if (exitMode) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                exitMode = false; strokeActive = false; pending.clear()
                h.removeCallbacks(exitRunnable); showStrip(3000)
            }
            return
        }
        if (!running()) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { strokeActive = false; pending.clear() }
            return
        }

        val t = System.currentTimeMillis()
        when (a) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { pendingDowns++; pend(t, e, e.actionIndex, "DOWN") }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> pend(t, e, e.actionIndex, "UP")
            MotionEvent.ACTION_CANCEL -> for (k in 0 until e.pointerCount) pend(t, e, k, "CANCEL")
            MotionEvent.ACTION_MOVE -> if (t - lastMoveLog >= 100) {
                lastMoveLog = t
                for (k in 0 until e.pointerCount) pend(t, e, k, "MOVE")
            }
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) commitStroke(t)
    }

    private fun commitStroke(t: Long) {
        h.removeCallbacks(holdAlert)
        buffer.addAll(pending)
        touchCount += pendingDowns
        val alert = !strokeAlerted && pendingDowns > 0
        pending.clear(); pendingDowns = 0; strokeActive = false
        if (alert) alertar(t)
    }

    private fun pend(t: Long, e: MotionEvent, k: Int, act: String) {
        pending.add("T|$t|${e.getX(k).toInt()}|${e.getY(k).toInt()}|$act|${e.getPointerId(k)}")
    }

    /**
     * Reconhece um "L" tolerante: o traço tem dois trechos (canto = ponto mais afastado da reta início-fim),
     * o 1º descendo e o 2º indo para a direita (até ~50° de inclinação), com ângulo no canto entre ~50° e ~130°
     * (não precisa fechar 90° exatos) e canto arredondado/com pontos intermediários.
     */
    private fun isL(): Boolean {
        val n = stroke.size / 2
        if (n < 3) return false
        val minDim = minOf(colorView.width, colorView.height).toFloat()
        val minLen = minDim * Cfg.L_MIN_FRAC
        val tol = minDim * 0.10f
        val sx = stroke[0]; val sy = stroke[1]
        val ex = stroke[2 * (n - 1)]; val ey = stroke[2 * (n - 1) + 1]
        val dx = ex - sx; val dy = ey - sy
        val dl = hypot(dx, dy)
        if (dl < minLen) return false
        var corner = 0; var best = -1f
        for (j in 0 until n) {
            val d = abs(dx * (stroke[2 * j + 1] - sy) - dy * (stroke[2 * j] - sx)) / dl
            if (d > best) { best = d; corner = j }
        }
        val cx = stroke[2 * corner]; val cy = stroke[2 * corner + 1]
        val l1x = cx - sx; val l1y = cy - sy
        val l2x = ex - cx; val l2y = ey - cy
        val len1 = hypot(l1x, l1y); val len2 = hypot(l2x, l2y)
        if (len1 < minLen || len2 < minLen) return false
        if (l1y <= 0f || abs(l1x) > l1y * 1.2f) return false      // 1º trecho: para baixo (até ~50° de inclinação)
        if (l2x <= 0f || abs(l2y) > l2x * 1.2f) return false      // 2º trecho: para a direita (até ~50°)
        val cos = (-(l1x * l2x + l1y * l2y)) / (len1 * len2)       // ângulo interno no canto
        if (abs(cos) > 0.643f) return false                        // fora de ~50°..130°
        var len = 0f
        for (j in 0 until n) {
            val px = stroke[2 * j]; val py = stroke[2 * j + 1]
            if (minOf(distSeg(px, py, sx, sy, cx, cy), distSeg(px, py, cx, cy, ex, ey)) > tol) return false
            if (j > 0) len += hypot(px - stroke[2 * j - 2], py - stroke[2 * j - 1])
        }
        return len <= 1.6f * (len1 + len2)                         // não pode ser um rabisco
    }

    private fun distSeg(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax; val vy = by - ay
        val l2 = vx * vx + vy * vy
        val u = if (l2 == 0f) 0f else (((px - ax) * vx + (py - ay) * vy) / l2).coerceIn(0f, 1f)
        return hypot(px - (ax + u * vx), py - (ay + u * vy))
    }

    /**
     * Alerta a cada novo toque registrado:
     *  - toque normal (campainha ligada e sem Não Perturbe): som agudo PRÓPRIO do app, alto, diferente de notificação;
     *  - silencioso, vibrar ou Não Perturbe: vibração longa.
     *  Em ambos os casos a tela pisca entre preto e branco (uma troca por quadro da tela, durante FLASH_MS).
     */
    private fun alertar(t: Long) {
        if (t - lastVib < Cfg.VIBRACAO_MS + 500) return
        lastVib = t
        flashStart = SystemClock.elapsedRealtime(); flashFrame = 0
        if (modoSom()) tocarSom() else vibrar()
    }

    private fun modoSom(): Boolean = try {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val f = nm.currentInterruptionFilter
        am.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            (f == NotificationManager.INTERRUPTION_FILTER_ALL || f == NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
    } catch (_: Exception) { false }

    @Suppress("DEPRECATION")
    private fun vibrar() {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31)
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            v.vibrate(VibrationEffect.createOneShot(Cfg.VIBRACAO_MS, VibrationEffect.DEFAULT_AMPLITUDE), attrs)
        } catch (_: Exception) { }
    }

    /** Três bipes agudos gerados por código (sem arquivo de áudio), no volume de alarme (elevado ao máximo durante o teste). */
    private fun tocarSom() {
        try {
            if (prevAlarmVol < 0) {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                prevAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
        } catch (_: Exception) { }
        try {
            val tr = beep ?: criarBipe().also { beep = it }
            tr.stop()
            tr.reloadStaticData()
            tr.setVolume(1f)
            tr.play()
        } catch (_: Exception) { }
    }

    private fun criarBipe(): AudioTrack {
        val rate = 22050
        val on = rate * 150 / 1000
        val off = rate * 100 / 1000
        val pcm = ShortArray(3 * on + 2 * off)
        var idx = 0
        for (k in 0 until 3) {
            for (n in 0 until on) {
                val env = minOf(1f, n / 110f, (on - n) / 110f)
                pcm[idx++] = (Math.sin(2.0 * Math.PI * Cfg.SOM_HZ * n / rate) * 32000 * env).toInt().toShort()
            }
            if (k < 2) idx += off
        }
        val tr = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC).build()
        tr.write(pcm, 0, pcm.size)
        return tr
    }

    override fun onDestroy() {
        super.onDestroy()
        exitDialog?.let { try { it.setOnDismissListener(null); it.dismiss() } catch (_: Exception) { } }
        try { beep?.release() } catch (_: Exception) { }
        try {
            if (prevAlarmVol >= 0)
                (getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, prevAlarmVol, 0)
        } catch (_: Exception) { }
    }

    private fun logPtr(t: Long, e: MotionEvent, k: Int, act: String) {
        buffer.add("T|$t|${e.getX(k).toInt()}|${e.getY(k).toInt()}|$act|${e.getPointerId(k)}")
    }

    // ---------- Imersivo ----------

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}

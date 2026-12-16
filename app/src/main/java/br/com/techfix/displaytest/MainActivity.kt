package br.com.techfix.displaytest

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

val AZUL = Color.parseColor("#1E6BFF")

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER
    if (bold) setTypeface(typeface, Typeface.BOLD)
}

fun Context.button(s: String, bg: Int, fg: Int = Color.WHITE) = Button(this).apply {
    text = s; textSize = 18f; setTextColor(fg); setBackgroundColor(bg); isAllCaps = false
    minHeight = dp(64)
}

class MainActivity : Activity() {
    private lateinit var chargerTv: TextView
    private lateinit var batteryTv: TextView
    private lateinit var hintTv: TextView
    private lateinit var startBtn: Button
    private lateinit var histBtn: Button
    private var plugged = false
    private var askedRecovery = false
    private var durMs = Cfg.DURACAO_MS
    private lateinit var infoTv: TextView
    private lateinit var durBtn: Button

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = refresh(i)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(24)); setBackgroundColor(Color.BLACK)
        }
        col.addView(text("TECH FIX", 34f, AZUL, true))
        col.addView(text("DISPLAY TEST", 26f, Color.WHITE, true))
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
        col.addView(text("versão $ver", 13f, Color.GRAY))
        chargerTv = text("", 24f, Color.WHITE, true).apply { setPadding(0, dp(32), 0, dp(8)) }
        batteryTv = text("", 18f)
        col.addView(chargerTv); col.addView(batteryTv)
        infoTv = text("", 17f).apply { setPadding(0, dp(24), 0, dp(8)) }
        col.addView(infoTv)
        durBtn = button("", Color.parseColor("#333333")).apply { setOnClickListener { chooseDuration() } }
        col.addView(durBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        durMs = getSharedPreferences("cfg", MODE_PRIVATE).getLong("dur", Cfg.DURACAO_MS)
        updateInfo()
        hintTv = text("", 16f, Color.parseColor("#FFB300"))
        col.addView(hintTv)
        startBtn = button("INICIAR TESTE", AZUL).apply { setOnClickListener { confirmStart() } }
        col.addView(startBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        histBtn = button("RESULTADOS ANTERIORES", Color.parseColor("#333333")).apply { setOnClickListener { history() } }
        col.addView(histBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        col.addView(text(
            "Brilho máximo por 24 h aquece o aparelho. Use superfície ventilada, não cubra a tela e " +
                "interrompa o teste se houver aquecimento anormal, bateria estufada ou cheiro.\n" +
                "Não saia do app nem bloqueie a tela durante o teste.", 13f, Color.LTGRAY
        ).apply { setPadding(0, dp(24), 0, 0) })
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); isFillViewport = true; addView(col) })
    }

    override fun onResume() {
        super.onResume()
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i = if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, f)
        refresh(i)
        histBtn.visibility = if (Store.list(this).isEmpty()) View.GONE else View.VISIBLE
        if (!askedRecovery) { askedRecovery = true; offerRecovery(); Updater.check(this) }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(receiver) } catch (_: Exception) { }
    }

    private fun refresh(i: Intent?) {
        plugged = Store.plugged(i)
        chargerTv.text = if (plugged) "CARREGADOR CONECTADO" else "CARREGADOR DESCONECTADO"
        chargerTv.setTextColor(if (plugged) Color.parseColor("#00C853") else Color.parseColor("#FF3B30"))
        val p = Store.percent(i)
        batteryTv.text = if (p >= 0) "Bateria: $p%" else ""
        startBtn.alpha = if (plugged) 1f else 0.4f
        hintTv.text = if (plugged) "" else "Conecte o carregador para iniciar o teste.\nOu toque em INICIAR TESTE para prosseguir sem carregador (com aviso)."
    }

    private fun warnNoCharger() {
        AlertDialog.Builder(this).setTitle("Carregador não conectado")
            .setMessage("O aparelho não está recebendo alimentação externa.\n\n" +
                "Se continuar, a bateria vai descarregar durante o teste e o aparelho pode desligar inesperadamente.\n\n" +
                "O app vai registrar no relatório que o teste foi feito sem carregador, junto com o nível de bateria, " +
                "para você saber depois se o aparelho desligou por bateria fraca.\n\nDeseja prosseguir mesmo assim?")
            .setPositiveButton("PROSSEGUIR SEM CARREGADOR") { _, _ ->
                startActivity(Intent(this, TestActivity::class.java).putExtra("dur", durMs).putExtra("nocharger", true))
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun updateInfo() {
        val d = Cfg.nomeDuracao(durMs)
        infoTv.text = "Duração: " + (if (durMs == 0L) "INFINITA (até o técnico encerrar)" else "$d válidas") +
            "\nBrilho: 100%\nCores: degradê contínuo (branco, vermelho, verde, azul, preto e todo o espectro)\n" +
            "Ciclo completo: ${Cfg.CICLO_COR_MS / 1000} s"
        durBtn.text = "Duração do teste: " + (if (durMs == 0L) "Infinito" else d)
    }

    private fun chooseDuration() {
        AlertDialog.Builder(this).setTitle("Duração do teste")
            .setSingleChoiceItems(Cfg.DURACOES_NOMES, Cfg.DURACOES.indexOf(durMs)) { d, w ->
                durMs = Cfg.DURACOES[w]
                getSharedPreferences("cfg", MODE_PRIVATE).edit().putLong("dur", durMs).apply()
                updateInfo(); d.dismiss()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun confirmStart() {
        if (!plugged) { warnNoCharger(); return }
        AlertDialog.Builder(this).setTitle(if (durMs == 0L) "Iniciar teste contínuo (infinito)?" else "Iniciar teste de ${Cfg.nomeDuracao(durMs)}?")
            .setMessage("A tela ficará em brilho máximo e ligada. Para encerrar, desenhe um L na tela (um traço para baixo e outro para a direita, sem tirar o dedo) e confirme ou segure o canto superior esquerdo por 3 segundos.")
            .setPositiveButton("INICIAR") { _, _ -> startActivity(Intent(this, TestActivity::class.java).putExtra("dur", durMs)) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun offerRecovery() {
        val id = Store.list(this).firstOrNull() ?: return
        val s = Store.load(this, id)
        if (s.endState != null || (s.durationMs > 0 && s.validMs >= s.durationMs)) return
        AlertDialog.Builder(this).setTitle("Sessão interrompida encontrada")
            .setMessage("Início: ${Store.fmtDate(s.start)}\nTempo válido: ${Store.fmtDur(s.validMs)}" + (if (s.durationMs > 0) " de ${Store.fmtDur(s.durationMs)}" else " (infinito)") + "\n\nDeseja retomar?")
            .setPositiveButton("Retomar") { _, _ ->
                if (plugged || s.noCharger) startActivity(Intent(this, TestActivity::class.java).putExtra("resume", id))
                else AlertDialog.Builder(this).setMessage("Conecte o carregador e toque em Retomar novamente (reabra o app).").setPositiveButton("OK", null).show()
            }
            .setNeutralButton("Ver resultado") { _, _ -> startActivity(Intent(this, ResultActivity::class.java).putExtra("id", id)) }
            .setNegativeButton("Depois", null).show()
    }

    private fun history() {
        val ids = Store.list(this)
        val labels = ids.map {
            val s = Store.load(this, it)
            Store.fmtDate(s.start) + " — " + Store.fmtDur(s.validMs) + " — " +
                when (s.endState) { "completed" -> "concluído"; "user" -> "interrompido"; else -> "incompleto" }
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Resultados anteriores")
            .setItems(labels) { _, w -> startActivity(Intent(this, ResultActivity::class.java).putExtra("id", ids[w])) }
            .setNegativeButton("Fechar", null).show()
    }
}

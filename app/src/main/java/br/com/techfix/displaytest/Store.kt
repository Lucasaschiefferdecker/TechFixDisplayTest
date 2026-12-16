package br.com.techfix.displaytest

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Constantes do teste. INTERVALO_COR_MS é a constante configurável pedida no projeto. */
object Cfg {
    const val DURACAO_MS = 24L * 60 * 60 * 1000 // padrão
    const val H = 60L * 60 * 1000
    const val VIBRACAO_MS = 1000L // vibração a cada toque registrado (modo silencioso/vibrar/Não Perturbe)
    const val L_MIN_FRAC = 0.15f  // tamanho mínimo de cada traço do L (fração do menor lado da tela)
    const val L_CONFIRMA_MS = 10_000L // tempo para confirmar o encerramento pelo L
    /** Repositório no GitHub (dono/nome) onde as Releases são publicadas, usado pelo verificador de atualização. */
    const val GITHUB_REPO = "Lucasaschiefferdecker/TechFixDisplayTest"
    const val FLASH_MS = 2000L    // duração do pisca preto/branco a cada toque registrado (sinal visual do toque fantasma)
    const val SOM_HZ = 2800.0     // frequência do bipe próprio (modo toque normal)
    /** Opções de duração (0 = infinito). */
    val DURACOES = longArrayOf(1 * H, 6 * H, 12 * H, 24 * H, 48 * H, 0L)
    val DURACOES_NOMES = arrayOf("1 hora", "6 horas", "12 horas", "24 horas", "48 horas", "Infinito (até o técnico encerrar)")
    fun nomeDuracao(ms: Long) = DURACOES.indexOf(ms).let { if (it < 0) fmtH(ms) else DURACOES_NOMES[it] }
    private fun fmtH(ms: Long) = (ms / H).toString() + " horas"
    /** Duração de um ciclo completo do degradê (branco > espectro > preto > branco). */
    const val CICLO_COR_MS = 60_000L
    private val CHAVES = intArrayOf(
        0xFFFFFFFF.toInt(), // branco
        0xFFFF0000.toInt(), // vermelho
        0xFFFFFF00.toInt(), // amarelo
        0xFF00FF00.toInt(), // verde
        0xFF00FFFF.toInt(), // ciano
        0xFF0000FF.toInt(), // azul
        0xFFFF00FF.toInt(), // magenta
        0xFF000000.toInt()  // preto
    )

    /** Cor do degradê contínuo no instante ms (tempo válido de teste). */
    fun corEm(ms: Long): Int {
        val pos = (ms % CICLO_COR_MS).toDouble() / CICLO_COR_MS * CHAVES.size
        val i = pos.toInt() % CHAVES.size
        val f = (pos - pos.toInt()).toFloat()
        val a = CHAVES[i]; val b = CHAVES[(i + 1) % CHAVES.size]
        fun ch(sh: Int) = (((a shr sh) and 0xFF) + ((((b shr sh) and 0xFF) - ((a shr sh) and 0xFF)) * f)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

class Touch(val t: Long, val x: Float, val y: Float, val act: String, val pid: Int)

class Summary(
    val id: String,
    val start: Long,
    val model: String,
    val android: String,
    val validMs: Long,
    val endState: String?,   // completed | user | null (sem fim registrado)
    val endAt: Long,
    val chargerEvents: List<Pair<Long, Boolean>>,
    val touches: List<Touch>,
    val notes: List<Pair<Long, String>>,
    val maxTempC: Float,
    val durationMs: Long,    // 0 = infinito (teste contínuo)
    val screenW: Int,
    val screenH: Int,
    val noCharger: Boolean,  // teste iniciado sem carregador (autorizado pelo técnico)
    val lastBatPct: Int,     // último nível de bateria registrado (-1 = desconhecido)
    val lastBatAt: Long
) {
    val contacts get() = touches.count { it.act == "DOWN" }
    val disconnects get() = chargerEvents.count { !it.second }
}

/**
 * Armazenamento local em arquivo de texto apenas-anexar (um por sessão).
 * Se o processo morrer, tudo o que já foi gravado continua íntegro.
 *
 * S|inicio|modelo|android      V|t|msValidos      C|t|0/1
 * T|t|x|y|acao|ponteiro        B|t|tempC          N|t|nota        E|t|estado
 */
object Store {
    private fun dir(c: Context) = File(c.filesDir, "sessions").apply { mkdirs() }
    private fun file(c: Context, id: String) = File(dir(c), "$id.log")

    fun newId() = System.currentTimeMillis().toString()

    fun append(c: Context, id: String, lines: List<String>) {
        if (lines.isEmpty()) return
        try {
            FileWriter(file(c, id), true).use { w -> lines.forEach { w.write(it); w.write("\n") } }
        } catch (_: Exception) { }
    }

    fun list(c: Context): List<String> =
        dir(c).listFiles()?.filter { it.extension == "log" }?.map { it.nameWithoutExtension }
            ?.sortedDescending() ?: emptyList()

    fun load(c: Context, id: String): Summary {
        var start = id.toLongOrNull() ?: 0L
        var model = "?"; var android = "?"; var valid = 0L
        var end: String? = null; var endAt = 0L; var maxT = Float.NaN; var dur = Cfg.DURACAO_MS
        var sw = 0; var sh = 0; var noCh = false; var batPct = -1; var batAt = 0L
        val ch = ArrayList<Pair<Long, Boolean>>(); val tc = ArrayList<Touch>(); val nt = ArrayList<Pair<Long, String>>()
        var lastT = 0L
        try {
            file(c, id).forEachLine { line ->
                val p = line.split("|")
                try {
                    when (p[0]) {
                        "S" -> { start = p[1].toLong(); model = p[2]; android = p[3] }
                        "D" -> dur = p[2].toLong()
                        "W" -> { sw = p[2].toInt(); sh = p[3].toInt() }
                        "M" -> noCh = p[2] == "1"
                        "L" -> { batPct = p[2].toInt(); batAt = p[1].toLong() }
                        "V" -> { valid = p[2].toLong(); lastT = p[1].toLong() }
                        "C" -> ch.add(p[1].toLong() to (p[2] == "1"))
                        "T" -> tc.add(Touch(p[1].toLong(), p[2].toFloat(), p[3].toFloat(), p[4], p[5].toInt()))
                        "B" -> { val v = p[2].toFloat(); if (maxT.isNaN() || v > maxT) maxT = v }
                        "N" -> nt.add(p[1].toLong() to p[2])
                        "E" -> { end = p[2]; endAt = p[1].toLong() }
                    }
                } catch (_: Exception) { /* linha truncada por queda de energia: ignora */ }
            }
        } catch (_: Exception) { }
        if (end == null) endAt = lastT
        return Summary(id, start, model, android, valid, end, endAt, ch, tc, nt, maxT, dur, sw, sh, noCh, batPct, batAt)
    }

    // ---------- Utilidades de formato / relatório ----------

    fun fmtDate(t: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(t))

    fun fmtDur(ms: Long): String {
        val s = ms / 1000
        return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    }

    fun stateLabel(s: Summary) = when (s.endState) {
        "completed" -> "CONCLUÍDO"
        "user" -> if (s.durationMs == 0L) "ENCERRADO PELO TÉCNICO (teste contínuo, sem limite de tempo)"
                  else "INTERROMPIDO (encerrado pelo técnico)"
        else -> "INCOMPLETO (sessão não finalizada: reinício, queda de energia ou app encerrado)"
    }

    fun reportTxt(s: Summary, maxTouches: Int = Int.MAX_VALUE): String {
        val b = StringBuilder()
        b.append("TECH FIX DISPLAY TEST — RELATÓRIO\n\n")
        b.append("Resultado: ").append(stateLabel(s)).append('\n')
        if (s.endState == "completed")
            b.append(fmtDur(s.durationMs)).append(" concluídas — ").append(
                if (s.touches.isEmpty()) "nenhum evento de toque inesperado registrado.\n"
                else "${s.contacts} contato(s) de toque registrado(s).\n"
            )
        b.append("Duração válida acumulada: ").append(fmtDur(s.validMs)).append(if (s.durationMs == 0L) " (sem limite de tempo)" else " de " + fmtDur(s.durationMs)).append('\n')
        b.append("Início: ").append(fmtDate(s.start)).append('\n')
        b.append("Término/última atividade: ").append(if (s.endAt > 0) fmtDate(s.endAt) else "-").append('\n')
        b.append("Aparelho: ").append(s.model).append(" — Android ").append(s.android).append('\n')
        b.append("Desconexões do carregador: ").append(s.disconnects).append('\n')
        if (s.noCharger) {
            b.append("Modo: SEM CARREGADOR (iniciado com autorização do técnico)\n")
            if (s.lastBatPct >= 0)
                b.append("Último nível de bateria registrado: ").append(s.lastBatPct).append("% às ").append(fmtDate(s.lastBatAt)).append('\n')
            if (s.endState == null)
                b.append("ATENÇÃO: sessão não finalizada. O aparelho pode ter desligado inesperadamente por bateria descarregada ")
                    .append("(veja o último nível acima) ou o app foi encerrado.\n")
        }
        b.append("Contatos de toque registrados: ").append(s.contacts)
            .append(" (").append(s.touches.size).append(" eventos)\n")
        if (!s.maxTempC.isNaN()) b.append("Temperatura máx. da bateria: ").append("%.1f °C".format(s.maxTempC))
            .append(" (não é a temperatura do painel)\n")

        b.append("\nCARREGADOR\n")
        if (s.chargerEvents.isEmpty()) b.append("  sem transições\n")
        s.chargerEvents.forEach { b.append("  ").append(fmtDate(it.first)).append(if (it.second) "  conectado\n" else "  DESCONECTADO\n") }

        b.append("\nINTERRUPÇÕES / AVISOS\n")
        if (s.notes.isEmpty()) b.append("  nenhum\n")
        s.notes.forEach { b.append("  ").append(fmtDate(it.first)).append("  ").append(it.second).append('\n') }

        b.append("\nEVENTOS DE TOQUE REGISTRADOS (horário, x, y, tipo, ponteiro)\n")
        if (s.touches.isEmpty()) b.append("  nenhum\n")
        s.touches.take(maxTouches).forEach {
            b.append("  ").append(fmtDate(it.t)).append("  x=%.0f y=%.0f  %s  #%d\n".format(it.x, it.y, it.act, it.pid))
        }
        if (s.touches.size > maxTouches) b.append("  ... +${s.touches.size - maxTouches} eventos (exporte o CSV para ver todos)\n")

        b.append("\nObservação: este relatório é um apoio ao diagnóstico, não uma certificação.\n")
        b.append("O app registra apenas eventos de toque entregues ao Android; um evento registrado pode ser\n")
        b.append("toque fantasma, acidental ou contato externo. O app não detecta, sozinho, falta de resposta do touch,\n")
        b.append("nem manchas, linhas ou cintilação: isso é avaliação visual do técnico.\n")
        return b.toString()
    }

    fun reportCsv(s: Summary): String {
        val b = StringBuilder("tipo,data_hora,x,y,acao,ponteiro,detalhe\n")
        b.append("sessao,").append(fmtDate(s.start)).append(",,,,,\"").append(stateLabel(s)).append(" valido=").append(fmtDur(s.validMs)).append("\"\n")
        s.chargerEvents.forEach { b.append("carregador,").append(fmtDate(it.first)).append(",,,,,").append(if (it.second) "conectado" else "desconectado").append('\n') }
        s.notes.forEach { b.append("nota,").append(fmtDate(it.first)).append(",,,,,\"").append(it.second).append("\"\n") }
        s.touches.forEach { b.append("toque,").append(fmtDate(it.t)).append(',').append(it.x.toInt()).append(',').append(it.y.toInt()).append(',').append(it.act).append(',').append(it.pid).append(",\n") }
        return b.toString()
    }

    // ---------- Bateria ----------

    /** Alimentação externa (AC, USB, wireless, dock) = EXTRA_PLUGGED diferente de zero. */
    fun plugged(i: Intent?) = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    fun percent(i: Intent?): Int {
        val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (l < 0 || s <= 0) -1 else l * 100 / s
    }

    fun tempC(i: Intent?): Float {
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        return if (t == Int.MIN_VALUE) Float.NaN else t / 10f
    }

    fun sticky(c: Context): Intent? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
}

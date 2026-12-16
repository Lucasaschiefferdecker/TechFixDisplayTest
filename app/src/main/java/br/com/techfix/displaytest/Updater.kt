package br.com.techfix.displaytest

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Verificador de atualização: consulta a última Release do repositório no GitHub ao abrir o app.
 * Se a versão publicada for maior que a instalada, mostra um aviso com botão para baixar o APK.
 * Sem internet, repositório não configurado ou qualquer erro: não faz nada e não incomoda o técnico.
 */
object Updater {
    private var checked = false

    fun check(a: Activity) {
        if (checked || Cfg.GITHUB_REPO.startsWith("SEU_USUARIO")) return
        checked = true
        val atual = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: return } catch (_: Exception) { return }
        Thread {
            try {
                val c = URL("https://api.github.com/repos/${Cfg.GITHUB_REPO}/releases/latest").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                if (c.responseCode != 200) return@Thread
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val tag = j.optString("tag_name")
                if (!maior(tag, atual)) return@Thread
                var link = j.optString("html_url")
                val assets = j.optJSONArray("assets")
                if (assets != null) for (k in 0 until assets.length()) {
                    val o = assets.getJSONObject(k)
                    if (o.optString("name").endsWith(".apk")) { link = o.optString("browser_download_url"); break }
                }
                val notas = j.optString("body").trim().take(600)
                a.runOnUiThread { if (!a.isFinishing && !a.isDestroyed) avisar(a, tag, atual, notas, link) }
            } catch (_: Exception) { }
        }.start()
    }

    private fun avisar(a: Activity, tag: String, atual: String, notas: String, link: String) {
        AlertDialog.Builder(a).setTitle("Atualização disponível")
            .setMessage("Nova versão: ${tag.trimStart('v', 'V')}\nVersão instalada: $atual" +
                (if (notas.isNotEmpty()) "\n\n$notas" else ""))
            .setPositiveButton("Baixar") { _, _ ->
                try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } catch (_: Exception) { }
            }
            .setNegativeButton("Depois", null).show()
    }

    /** Compara versões numéricas tipo "v1.10" > "1.9". */
    internal fun maior(nova: String, atual: String): Boolean {
        fun partes(s: String) = s.trim().trimStart('v', 'V').split('.', '-').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val n = partes(nova); val c = partes(atual)
        for (i in 0 until maxOf(n.size, c.size)) {
            val x = n.getOrElse(i) { 0 }; val y = c.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

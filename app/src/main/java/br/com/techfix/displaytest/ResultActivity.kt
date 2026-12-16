package br.com.techfix.displaytest

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class ResultActivity : Activity() {
    private lateinit var s: Summary

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        s = Store.load(this, intent.getStringExtra("id") ?: "")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(16)) }
        col.addView(text("RESULTADO", 26f, AZUL, true))
        col.addView(TextView(this).apply {
            text = Store.reportTxt(s, maxTouches = 200)
            setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
            setPadding(0, dp(16), 0, dp(16))
        })
        if (s.touches.isNotEmpty())
            col.addView(button("VER MAPA DE TOQUES", Color.parseColor("#0B8F3A")).apply {
                setOnClickListener { startActivity(Intent(this@ResultActivity, TouchMapActivity::class.java).putExtra("id", s.id)) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        col.addView(button("COMPARTILHAR (TXT)", AZUL).apply { setOnClickListener { shareTxt() } })
        col.addView(button("SALVAR CSV", Color.parseColor("#333333")).apply { setOnClickListener { saveCsv() } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        col.addView(button("FECHAR", Color.parseColor("#333333")).apply { setOnClickListener { finish() } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); addView(col) })
    }

    private fun shareTxt() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Tech Fix Display Test " + Store.fmtDate(s.start))
            .putExtra(Intent.EXTRA_TEXT, Store.reportTxt(s))
        startActivity(Intent.createChooser(i, "Compartilhar relatório"))
    }

    @Suppress("DEPRECATION")
    private fun saveCsv() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "TechFix_DisplayTest_${s.id}.csv")
        startActivityForResult(i, 7)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (req != 7 || res != RESULT_OK) return
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(Store.reportCsv(s).toByteArray()) }
            Toast.makeText(this, "CSV salvo", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Falha ao salvar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

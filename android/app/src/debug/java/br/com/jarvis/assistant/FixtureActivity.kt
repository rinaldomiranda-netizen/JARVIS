package br.com.jarvis.assistant

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Tela simples usada apenas nos testes instrumentados (versão debug).
 * Serve como alvo conhecido para tocar, digitar, rolar, ler e fazer OCR pela acessibilidade.
 */
class FixtureActivity : Activity() {
    lateinit var scroll: ScrollView
    lateinit var title: TextView
    lateinit var counterText: TextView
    lateinit var incrementButton: Button
    lateinit var nameField: EditText
    lateinit var passwordField: EditText
    var counter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.WHITE)
        }
        title = TextView(this).apply {
            text = "JARVIS OCR TESTE"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            isFocusable = false
        }
        column.addView(title)
        // Espaço para que os alvos fiquem abaixo do controle flutuante do JARVIS.
        column.addView(TextView(this).apply { height = dp(260) })
        counterText = TextView(this).apply {
            text = "Contador: 0"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }
        column.addView(counterText)
        incrementButton = Button(this).apply {
            text = "Incrementar"
            isAllCaps = false
            setOnClickListener {
                counter++
                counterText.text = "Contador: $counter"
            }
        }
        column.addView(incrementButton)
        nameField = EditText(this).apply {
            hint = "Nome"
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Color.BLACK)
        }
        column.addView(nameField)
        passwordField = EditText(this).apply {
            hint = "Senha"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText("segredo123")
            setTextColor(Color.BLACK)
        }
        column.addView(passwordField)
        for (i in 1..60) {
            column.addView(TextView(this).apply {
                text = "Item de lista $i"
                setTextColor(Color.DKGRAY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setPadding(0, dp(10), 0, dp(10))
            })
        }
        scroll = ScrollView(this).apply { addView(column) }
        setContentView(scroll)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

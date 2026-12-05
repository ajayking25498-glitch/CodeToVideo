package com.example.codetovideo

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.*

class MainActivity : Activity() {

    private lateinit var code: EditText
    private lateinit var title: EditText
    private lateinit var speed: Spinner
    private lateinit var shape: Spinner
    private lateinit var go: Button
    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(16, 20, 28))
            setPadding(dp(16), dp(24), dp(16), dp(16))
        }
        fun label(t: String) = TextView(this).apply {
            text = t; setTextColor(Color.rgb(139, 149, 171)); textSize = 13f
            setPadding(0, dp(10), 0, dp(2))
        }
        root.addView(TextView(this).apply {
            text = "Code to Video"; setTextColor(Color.WHITE); textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        })

        code = EditText(this).apply {
            setText("fun main() {\n    val items = listOf(1, 2, 3)\n    println(items.sum())\n}")
            typeface = Typeface.MONOSPACE; textSize = 13f
            setTextColor(Color.WHITE); setBackgroundColor(Color.rgb(26, 32, 48))
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        root.addView(label("Write or paste your code"))
        root.addView(code, LinearLayout.LayoutParams(-1, 0, 1f))

        title = EditText(this).apply {
            setText("Main.kt"); setTextColor(Color.WHITE); setSingleLine()
        }
        root.addView(label("Title")); root.addView(title)

        speed = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Slow", "Normal", "Fast"))
            setSelection(1)
        }
        shape = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Vertical 9:16", "Wide 16:9"))
        }
        root.addView(label("Typing speed")); root.addView(speed)
        root.addView(label("Shape")); root.addView(shape)

        go = Button(this).apply { text = "Make video"; setOnClickListener { start() } }
        root.addView(go, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        status = TextView(this).apply { setTextColor(Color.rgb(139, 149, 171)) }
        root.addView(status)
        setContentView(root)
    }

    private fun start() {
        val text = code.text.toString()
        if (text.isBlank()) { status.text = "Write some code first."; return }
        val (w, h) = if (shape.selectedItemPosition == 0) 720 to 1280 else 1280 to 720
        val cps = floatArrayOf(9f, 18f, 36f)[speed.selectedItemPosition]
        val name = "code-video-${System.currentTimeMillis()}.mp4"
        val ttl = title.text.toString().ifBlank { "code" }

        go.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            var uri: android.net.Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CodeToVideo")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
                contentResolver.openFileDescriptor(uri, "w")!!.use { pfd ->
                    CodeVideoEncoder(w, h).encode(pfd.fileDescriptor, text, ttl, cps) { p ->
                        runOnUiThread { status.text = "Recording… $p%" }
                    }
                }
                contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
                runOnUiThread { status.text = "Saved to Movies/CodeToVideo/$name" }
            } catch (e: Exception) {
                uri?.let { contentResolver.delete(it, null, null) }
                runOnUiThread { status.text = "Failed: ${e.message}" }
            } finally {
                runOnUiThread {
                    go.isEnabled = true
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }.start()
    }
}

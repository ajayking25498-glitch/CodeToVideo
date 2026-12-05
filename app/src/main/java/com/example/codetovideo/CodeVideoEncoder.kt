package com.example.codetovideo

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Renders code being typed and encodes it to an H.264 MP4 using MediaCodec. */
class CodeVideoEncoder(private val w: Int, private val h: Int, private val fps: Int = 30) {

    private val keywords = setOf(
        "fn", "let", "mut", "pub", "use", "struct", "impl", "enum", "match", "if", "else", "elif",
        "for", "while", "loop", "return", "const", "static", "mod", "trait", "def", "class",
        "import", "from", "function", "var", "val", "fun", "async", "await", "new", "in", "true",
        "false", "self", "this", "None", "Some", "Ok", "Err", "int", "string", "True", "False",
        "and", "or", "not", "with", "as", "try", "except", "catch", "throw", "void", "public",
        "private", "static", "package", "null"
    )
    private val token = Regex(
        """(//.*|#.*)|("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*')|(\b\d+(?:\.\d+)?\b)|(\b[A-Za-z_]\w*\b)|(\s+|.)"""
    )

    private val cBg = Color.rgb(16, 20, 28)
    private val cBar = Color.rgb(26, 32, 48)
    private val cText = Color.rgb(232, 236, 244)
    private val cKey = Color.rgb(255, 122, 178)
    private val cStr = Color.rgb(155, 227, 122)
    private val cNum = Color.rgb(255, 184, 107)
    private val cCom = Color.rgb(107, 122, 153)
    private val cCursor = Color.rgb(76, 194, 255)

    private fun colorize(line: String): IntArray {
        val out = IntArray(line.length)
        var i = 0
        for (m in token.findAll(line)) {
            val t = m.value
            val c = when {
                m.groups[1] != null -> cCom
                m.groups[2] != null -> cStr
                m.groups[3] != null -> cNum
                m.groups[4] != null -> if (t in keywords) cKey else cText
                else -> cText
            }
            for (j in t.indices) if (i + j < out.size) out[i + j] = c
            i += t.length
        }
        return out
    }

    fun encode(
        fd: FileDescriptor, rawCode: String, title: String, charsPerSec: Float,
        onProgress: (Int) -> Unit
    ) {
        val code = rawCode.replace("\t", "    ").replace("\r", "").trimEnd('\n')
        val lines = code.split("\n")
        val colors = lines.map { colorize(it) }
        val longest = max(20, lines.maxOf { it.length })
        val size = max(14f, min(w * 0.94f / (longest * 0.6f), w / 22f))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE; textSize = size
        }
        val cw = paint.measureText("M")
        val lh = size * 1.5f
        val barH = size * 2.4f
        val top = barH + size * 1.2f
        val left = size
        val rows = max(1, ((h - top - size) / lh).toInt())

        val starts = IntArray(lines.size)
        var total = 0
        for (i in lines.indices) { starts[i] = total; total += lines[i].length + 1 }
        total -= 1

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()
        val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var started = false
        val info = MediaCodec.BufferInfo()

        fun drain(end: Boolean) {
            if (end) codec.signalEndOfInputStream()
            while (true) {
                val i = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start(); started = true
                    }
                    i >= 0 -> {
                        val buf = codec.getOutputBuffer(i)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && started) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        fun drawFrame(c: Canvas, shown: Int, blink: Boolean) {
            c.drawColor(cBg)
            paint.color = cBar
            c.drawRect(0f, 0f, w.toFloat(), barH, paint)
            paint.color = cText
            c.drawText(title, left, barH * 0.65f, paint)
            var cl = 0
            for (i in starts.indices) if (starts[i] <= shown) cl = i
            val cc = shown - starts[cl]
            val first = max(0, cl - rows + 1)
            for (i in first..cl) {
                val text = if (i == cl) lines[i].take(cc) else lines[i]
                val col = colors[i]
                val y = top + (i - first) * lh
                var a = 0
                while (a < text.length) {
                    var b = a
                    while (b < text.length && col[b] == col[a]) b++
                    paint.color = col[a]
                    c.drawText(text, a, b, left + a * cw, y, paint)
                    a = b
                }
            }
            if (blink || shown < total) {
                paint.color = cCursor
                val x = left + cc * cw
                val y = top + (cl - first) * lh
                c.drawRect(x, y - size * 0.9f, x + cw * 0.6f, y + size * 0.3f, paint)
            }
        }

        try {
            val nFrames = ceil(total / charsPerSec * fps).toInt() + (fps * 1.5f).toInt()
            val frameNs = 1_000_000_000L / fps
            val t0 = System.nanoTime()
            for (k in 0 until nFrames) {
                val shown = min(total, (k.toFloat() / fps * charsPerSec).toInt())
                val c = surface.lockCanvas(null)
                try { drawFrame(c, shown, (k / (fps / 2)) % 2 == 0) }
                finally { surface.unlockCanvasAndPost(c) }
                drain(false)
                // Surface input stamps frames with wall-clock time, so pace in real time.
                val waitNs = t0 + (k + 1) * frameNs - System.nanoTime()
                if (waitNs > 0) Thread.sleep(waitNs / 1_000_000, (waitNs % 1_000_000).toInt())
                onProgress(k * 100 / nFrames)
            }
            drain(true)
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            try { if (started) muxer.stop() } catch (_: Exception) {}
            muxer.release()
            surface.release()
        }
    }
}

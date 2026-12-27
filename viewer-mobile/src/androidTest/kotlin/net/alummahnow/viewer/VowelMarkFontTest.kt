package net.alummahnow.viewer

import android.graphics.Typeface
import android.os.Bundle
import android.os.Debug
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.alummahnow.player.captions.JOINING_SPACE
import net.alummahnow.player.captions.VowelMarkFont
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The caption font that adds vowel marks, unpacked and read on a device: how long it takes and what it holds in memory. */
@RunWith(AndroidJUnit4::class)
class VowelMarkFontTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun layout(text: String, font: Typeface) = StaticLayout.Builder
        .obtain(
            text,
            0,
            text.length,
            TextPaint().apply {
                typeface = font
                textSize = 48f
            },
            1_400
        )
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .build()

    @Test
    fun longLinesAreQuick() {
        val before = memory()
        val start = System.nanoTime()
        val font = checkNotNull(runBlocking { VowelMarkFont.load(instrumentation.targetContext) })
        val first = (System.nanoTime() - start) / NS_PER_MS
        val words = "نبدأ معا من أول سورة الكهف إن شاء الله تعالى ثم ننتقل بعد ذلك إلى الحديث عن آداب طلب العلم وأهله".split(' ')
        val times = (0 until 200).map { i ->
            val line = List(20) { words[(i * 7 + it * (1 + i % 5)) % words.size] + if (it % 4 == 0) "" else "ي" }
                .joinToString(JOINING_SPACE.toString())
            val from = System.nanoTime()
            layout(line, font)
            (System.nanoTime() - from) / NS_PER_MS
        }.sorted()
        val report = String.format(
            Locale.ROOT,
            "vowel marks: first use %.0f ms (off the main thread), median %.2f ms, slowest %.2f ms, memory +%d KB",
            first,
            times[times.size / 2],
            times.last(),
            memory() - before
        )
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$report\n") })
        android.util.Log.i("VowelMarkFontTest", report)
        assertTrue(report, times[times.size / 2] < FRAME_MS)
        val plain = "السلام عليكم ورحمة الله"
        assertTrue("the font is not the usual one", layout(plain, font).getLineWidth(0) != layout(plain, Typeface.DEFAULT).getLineWidth(0))
    }

    private fun memory(): Int = Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss

    private companion object {
        const val NS_PER_MS = 1e6
        const val FRAME_MS = 16.0
    }
}

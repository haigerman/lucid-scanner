package io.github.haigerman.lucidscanner

import io.github.haigerman.lucidscanner.scan.DocumentDetector
import io.github.haigerman.lucidscanner.scan.Luma
import io.github.haigerman.lucidscanner.scan.Pt
import io.github.haigerman.lucidscanner.scan.Quad
import io.github.haigerman.lucidscanner.scan.Sighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Weißes Papier auf hellem Holz: In der reinen Helligkeit liegen Papier und Holz dicht beieinander,
 * die Maserung streut stark. Außerdem wird das Papier zum Rand hin dunkler – genau dort hat die
 * Schwelle allein die Kante zu weit nach innen gelegt.
 */
class WoodTest {
    private val w = 360
    private val h = 480

    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Helles Holz (Birke/Eiche) mit Maserung; Papier mit Textzeilen, Schatten und dunklerem Rand. */
    private fun scene(quad: Quad, woodLight: Int = 205, edgeDarkening: Int = 45, seed: Long = 1): IntArray {
        val rnd = Random(seed)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val fx = (x + 0.5f) / w
                val fy = (y + 0.5f) / h
                // Maserung: Streifen mit Schwankung
                val grain = (18 * sin(fy * 90 + 3 * sin(fx * 7.0) + 2 * sin(fy * 13.0))).toInt() + rnd.nextInt(9) - 4
                val l = woodLight + grain
                var c = rgb(l, (l * 0.84).toInt(), (l * 0.62).toInt())
                val uv = inside(quad, fx, fy)
                if (uv != null) {
                    val (u, v) = uv
                    val edge = minOf(u, 1 - u, v, 1 - v)
                    // zum Rand hin dunkler (Wölbung, Streulicht), dazu ein Schatten nach rechts
                    var p = 236 - (edgeDarkening * (1 - edge / 0.06f).coerceIn(0f, 1f)).toInt() - (25 * u).toInt()
                    val line = (v * 40).toInt()
                    if ((v * 40) % 1f < 0.45f && u > 0.1f && u < 0.85f && v > 0.08f && v < 0.92f && line % 3 != 0) p -= 150
                    p += rnd.nextInt(7) - 3
                    c = rgb(p, p - 2, p - 6)
                }
                px[y * w + x] = c
            }
        }
        return px
    }

    /** Blattkoordinaten (u, v) für einen Punkt im Viereck, sonst null. */
    private fun inside(q: Quad, x: Float, y: Float): Pair<Float, Float>? {
        val c = q.corners
        for (i in 0 until 4) {
            val a = c[i]
            val b = c[(i + 1) % 4]
            if ((b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) < 0) return null
        }
        fun dist(a: Pt, b: Pt) = abs((b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)) / hypot(b.x - a.x, b.y - a.y)
        val dl = dist(q.bl, q.tl); val dr = dist(q.tr, q.br); val dt = dist(q.tl, q.tr); val db = dist(q.br, q.bl)
        return dl / (dl + dr) to dt / (dt + db)
    }

    private val sheets = listOf(
        Quad(Pt(0.17f, 0.13f), Pt(0.84f, 0.11f), Pt(0.87f, 0.88f), Pt(0.14f, 0.90f)),
        Quad(Pt(0.25f, 0.15f), Pt(0.76f, 0.16f), Pt(0.92f, 0.88f), Pt(0.08f, 0.87f)),
        Quad(Pt(0.22f, 0.10f), Pt(0.88f, 0.18f), Pt(0.78f, 0.90f), Pt(0.10f, 0.80f)),
    )

    @Test fun whitePaperOnLightWoodIsFound() {
        for ((i, q) in sheets.withIndex()) {
            for (wood in listOf(185, 205, 220)) {
                val px = scene(q, woodLight = wood, seed = i.toLong())
                val lum = Luma.fromArgb(px, w, h)
                val white = Luma.whitenessFromArgb(px, w, h)
                val d = DocumentDetector.detectBest(white.lum, lum.lum, w, h)
                assertEquals("Blatt $i auf Holz $wood", Sighting.FOUND, d.sighting)
                val err = d.quad!!.maxCornerDistance(q)
                assertTrue("Blatt $i auf Holz $wood: Eckenfehler $err", err < 0.008f)
            }
        }
    }

    @Test fun edgesAreNotPulledInward() {
        // Papier wird zum Rand hin um 45 Stufen dunkler: Die Kanten müssen trotzdem außen sitzen.
        for ((i, q) in sheets.withIndex()) {
            val px = scene(q, woodLight = 150, edgeDarkening = 60, seed = 10L + i)
            val d = DocumentDetector.detectBest(Luma.whitenessFromArgb(px, w, h).lum, Luma.fromArgb(px, w, h).lum, w, h)
            val found = d.quad!!
            // Jede gefundene Ecke höchstens einen knappen Pixel nach innen
            for (k in 0 until 4) {
                val t = q.corners[k]
                val f = found.corners[k]
                val dist = hypot((f.x - t.x) * w, (f.y - t.y) * h)
                assertTrue("Blatt $i, Ecke $k: $dist Pixel daneben", dist < 1.6f)
            }
        }
    }

    @Test fun whitenessSeparatesPaperFromWood() {
        val paper = Luma.whitenessFromArgb(intArrayOf(rgb(232, 230, 224)), 1, 1).lum[0]
        val wood = Luma.whitenessFromArgb(intArrayOf(rgb(215, 180, 133)), 1, 1).lum[0]
        val gray = Luma.whitenessFromArgb(intArrayOf(rgb(120, 120, 120)), 1, 1).lum[0]
        assertTrue("Papier $paper", paper > 210)
        assertTrue("Holz $wood", wood < 110)
        assertTrue("grau $gray", abs(gray - 120) <= 2) // grau bleibt, wie es ist
    }

    @Test fun cameraPlanesGiveTheSameWhitenessAsRgb() {
        // 4x2 Pixel, Farbe (U, V) je 2x2-Block
        val y = byteArrayOf(180.toByte(), 180.toByte(), 229.toByte(), 229.toByte(), 180.toByte(), 180.toByte(), 229.toByte(), 229.toByte())
        val u = byteArrayOf((128 - 28).toByte(), (128 - 3).toByte())
        val v = byteArrayOf((128 + 21).toByte(), (128 + 2).toByte())
        val (lum, white) = Luma.fromYuv(y, 4, 1, u, v, 2, 1, 0, 0, 4, 2, 0, 100)
        assertEquals(180, lum.lum[0])
        assertEquals(180 - 2 * 49, white.lum[0])
        assertEquals(229 - 2 * 5, white.lum[3])
    }
}

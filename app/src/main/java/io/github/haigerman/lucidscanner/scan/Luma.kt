package io.github.haigerman.lucidscanner.scan

import kotlin.math.abs

/**
 * Kleines, aufrecht gedrehtes Helligkeitsbild.
 *
 * Neben der Helligkeit gibt es den Weiß-Kanal: Helligkeit minus doppelte Farbigkeit. Weißes Papier
 * bleibt darin hell, Holz, Tischplatten und andere farbige Flächen werden deutlich dunkler – auch
 * wenn sie in der reinen Helligkeit fast so hell sind wie das Papier.
 */
class LumaImage(val lum: IntArray, val width: Int, val height: Int)

object Luma {

    /**
     * Verkleinert den Ausschnitt [cropLeft, cropTop, cropW, cropH] einer Y-Ebene (Kamerabild) auf
     * höchstens [maxSide] Pixel Kantenlänge und dreht ihn dabei um [rotation] Grad im Uhrzeigersinn,
     * sodass das Ergebnis aufrecht steht.
     */
    fun fromYPlane(
        data: ByteArray, rowStride: Int, pixelStride: Int,
        cropLeft: Int, cropTop: Int, cropW: Int, cropH: Int,
        rotation: Int, maxSide: Int,
    ): LumaImage {
        val f = maxOf(1, (maxOf(cropW, cropH) + maxSide - 1) / maxSide)
        val sw = cropW / f
        val sh = cropH / f
        val swap = rotation == 90 || rotation == 270
        val ow = if (swap) sh else sw
        val oh = if (swap) sw else sh
        val out = IntArray(ow * oh)
        val area = f * f
        for (sy in 0 until sh) {
            for (sx in 0 until sw) {
                var acc = 0
                for (dy in 0 until f) {
                    var p = (cropTop + sy * f + dy) * rowStride + (cropLeft + sx * f) * pixelStride
                    for (dx in 0 until f) {
                        acc += data[p].toInt() and 0xFF
                        p += pixelStride
                    }
                }
                val ux: Int
                val uy: Int
                when (rotation) {
                    90 -> { ux = sh - 1 - sy; uy = sx }
                    180 -> { ux = sw - 1 - sx; uy = sh - 1 - sy }
                    270 -> { ux = sy; uy = sw - 1 - sx }
                    else -> { ux = sx; uy = sy }
                }
                out[uy * ow + ux] = acc / area
            }
        }
        return LumaImage(out, ow, oh)
    }

    /** Gewicht der Farbigkeit im Weiß-Kanal. */
    private const val CHROMA_WEIGHT = 2

    fun whiteness(y: Int, u: Int, v: Int): Int = (y - CHROMA_WEIGHT * (abs(u) + abs(v))).coerceIn(0, 255)

    /**
     * Wie [fromYPlane], liefert aber Helligkeit und Weiß-Kanal. [uData]/[vData] sind die halb
     * aufgelösten Farbebenen des Kamerabilds (YUV 4:2:0).
     */
    fun fromYuv(
        yData: ByteArray, yRowStride: Int, yPixelStride: Int,
        uData: ByteArray, vData: ByteArray, uvRowStride: Int, uvPixelStride: Int,
        cropLeft: Int, cropTop: Int, cropW: Int, cropH: Int,
        rotation: Int, maxSide: Int,
    ): Pair<LumaImage, LumaImage> {
        val luma = fromYPlane(yData, yRowStride, yPixelStride, cropLeft, cropTop, cropW, cropH, rotation, maxSide)
        val f = maxOf(1, (maxOf(cropW, cropH) + maxSide - 1) / maxSide)
        val sw = cropW / f
        val sh = cropH / f
        val white = IntArray(luma.lum.size)
        for (sy in 0 until sh) {
            for (sx in 0 until sw) {
                // Farbe in der Mitte des Blocks; die Farbebenen haben halbe Auflösung
                val cx = (cropLeft + sx * f + f / 2) / 2
                val cy = (cropTop + sy * f + f / 2) / 2
                val p = cy * uvRowStride + cx * uvPixelStride
                val u = if (p < uData.size) (uData[p].toInt() and 0xFF) - 128 else 0
                val v = if (p < vData.size) (vData[p].toInt() and 0xFF) - 128 else 0
                val o = rotatedIndex(sx, sy, sw, sh, rotation, luma.width)
                white[o] = whiteness(luma.lum[o], u, v)
            }
        }
        return luma to LumaImage(white, luma.width, luma.height)
    }

    private fun rotatedIndex(sx: Int, sy: Int, sw: Int, sh: Int, rotation: Int, ow: Int): Int {
        val ux: Int
        val uy: Int
        when (rotation) {
            90 -> { ux = sh - 1 - sy; uy = sx }
            180 -> { ux = sw - 1 - sx; uy = sh - 1 - sy }
            270 -> { ux = sy; uy = sw - 1 - sx }
            else -> { ux = sx; uy = sy }
        }
        return uy * ow + ux
    }

    /** Weiß-Kanal aus ARGB-Pixeln (Farbanteile wie im Kamerabild nach BT.601). */
    fun whitenessFromArgb(pixels: IntArray, width: Int, height: Int): LumaImage {
        val out = IntArray(width * height)
        for (i in out.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = (r * 77 + g * 150 + b * 29) shr 8
            val u = (-43 * r - 85 * g + 128 * b) shr 8
            val v = (128 * r - 107 * g - 21 * b) shr 8
            out[i] = whiteness(y, u, v)
        }
        return LumaImage(out, width, height)
    }

    /** Helligkeit aus ARGB-Pixeln. */
    fun fromArgb(pixels: IntArray, width: Int, height: Int): LumaImage {
        val out = IntArray(width * height)
        for (i in out.indices) {
            val c = pixels[i]
            out[i] = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
        return LumaImage(out, width, height)
    }
}

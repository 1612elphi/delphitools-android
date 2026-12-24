package com.delphi.delphitools.tools.audiovideo

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object VideoToneMap {
    enum class Transfer { Hlg, Pq }

    // bt.2408 reference white, nits
    private const val WHITE = 203.0

    // hlg nominal peak, nits
    private const val PEAK = 1000.0
    private const val KNEE = 0.5

    private const val HLG_A = 0.17883277
    private const val HLG_B = 0.28466892
    private const val HLG_C = 0.55991073

    // system gamma less one
    private const val HLG_GAMMA = 0.2

    private const val PQ_PEAK = 10000.0
    private const val PQ_M1 = 0.1593017578125
    private const val PQ_M2 = 78.84375
    private const val PQ_C1 = 0.8359375
    private const val PQ_C2 = 18.8515625
    private const val PQ_C3 = 18.6875

    private val luminance = doubleArrayOf(0.2627, 0.678, 0.0593)

    // bt.2087, linear light
    private val toBt709 = listOf(
        doubleArrayOf(1.6605, -0.5876, -0.0728),
        doubleArrayOf(-0.1246, 1.1329, -0.0083),
        doubleArrayOf(-0.0182, -0.1006, 1.1187),
    )

    private const val TOP = PEAK / WHITE
    private const val REACH = (TOP - KNEE) / (1 - KNEE)

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    fun nits(signal: DoubleArray, transfer: Transfer): DoubleArray {
        val e = DoubleArray(3) { signal[it].coerceIn(0.0, 1.0) }
        return when (transfer) {
            Transfer.Hlg -> {
                val scene = DoubleArray(3) { if (e[it] < 0.5) e[it] * e[it] / 3 else (exp((e[it] - HLG_C) / HLG_A) + HLG_B) / 12 }
                val gain = PEAK * dot(luminance, scene).pow(HLG_GAMMA)
                DoubleArray(3) { scene[it] * gain }
            }
            Transfer.Pq -> DoubleArray(3) {
                val p = e[it].pow(1 / PQ_M2)
                PQ_PEAK * (max(p - PQ_C1, 0.0) / (PQ_C2 - PQ_C3 * p)).pow(1 / PQ_M1)
            }
        }
    }

    private fun rolled(light: Double): Double {
        if (light <= KNEE) return light
        val t = (min(light, TOP) - KNEE) / (1 - KNEE)
        return KNEE + (1 - KNEE) * t * (1 + t / (REACH * REACH)) / (1 + t)
    }

    // [shader] mirrors this
    fun sdr(signal: DoubleArray, transfer: Transfer): DoubleArray {
        val wide = nits(signal, transfer)
        val light = DoubleArray(3) { max(dot(toBt709[it], wide) / WHITE, 0.0) }
        // one gain keeps hue
        val most = max(light.max(), 0.000001)
        val gain = rolled(most) / most
        return DoubleArray(3) {
            val v = light[it] * gain
            if (v < 0.018) 4.5 * v else 1.099 * v.pow(0.45) - 0.099
        }
    }

    private fun vec3(values: DoubleArray) = "vec3(${values.joinToString()})"

    fun shader(transfer: Transfer): String {
        val nits = when (transfer) {
            Transfer.Hlg -> """
                vec3 scene = mix(e * e / 3.0, (exp((e - $HLG_C) / $HLG_A) + $HLG_B) / 12.0, step(0.5, e));
                vec3 wide = scene * $PEAK * pow(dot(${vec3(luminance)}, scene), $HLG_GAMMA);
            """
            Transfer.Pq -> """
                vec3 p = pow(e, vec3(1.0 / $PQ_M2));
                vec3 wide = $PQ_PEAK * pow(max(p - $PQ_C1, 0.0) / ($PQ_C2 - $PQ_C3 * p), vec3(1.0 / $PQ_M1));
            """
        }
        val (red, green, blue) = toBt709.map(::vec3)
        return """
            float rolled(float light) {
                if (light <= $KNEE) return light;
                float t = (min(light, $TOP) - $KNEE) / (1.0 - $KNEE);
                return $KNEE + (1.0 - $KNEE) * t * (1.0 + t / ($REACH * $REACH)) / (1.0 + t);
            }
            vec3 toSdr(vec3 signal) {
                vec3 e = clamp(signal, 0.0, 1.0);
                $nits
                vec3 light = max(vec3(dot($red, wide), dot($green, wide), dot($blue, wide)) / $WHITE, 0.0);
                float most = max(max(light.r, max(light.g, light.b)), 0.000001);
                vec3 v = light * (rolled(most) / most);
                return mix(4.5 * v, 1.099 * pow(v, vec3(0.45)) - 0.099, step(0.018, v));
            }
            """
    }
}

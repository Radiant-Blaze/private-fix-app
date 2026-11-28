package com.privatefix.app.domain

/**
 * Dynamic charge/discharge axis. Zero is included but is not forced to the middle:
 * all-positive data puts zero at the bottom, all-negative data puts it at the top,
 * and mixed data places it proportionally. Padding is added on the data side only.
 */
object PowerAxis {

    fun dynamic(values: List<Double>, paddingFraction: Double = 0.12): Pair<Double, Double> {
        val dataMin = values.minOrNull() ?: 0.0
        val dataMax = values.maxOrNull() ?: 0.0
        val low = minOf(0.0, dataMin)
        val high = maxOf(0.0, dataMax)
        val span = (high - low).coerceAtLeast(0.1)
        val pad = span * paddingFraction
        val min = if (dataMin < 0.0) low - pad else 0.0
        val max = if (dataMax > 0.0) high + pad else 0.0
        return if (min == max) min - 0.1 to max + 0.1 else min to max
    }
}

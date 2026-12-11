package io.github.pr0zak.avinoxsync.ride

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs

/**
 * Python's arithmetic where it differs from Kotlin's. The ride stats were
 * ported from a Python version and keep its rounding, so numbers stay the same
 * for rides stored before and after the port.
 */
internal object Py {
    /**
     * `sum()` of floats in CPython 3.12+: Neumaier compensated summation, the
     * compensation added at the end when it is finite and not zero. An empty
     * list gives 0.0 here; Python gives the int 0 (callers that write JSON
     * handle that).
     */
    fun sum(xs: Iterable<Double>): Double {
        var f = 0.0
        var c = 0.0
        for (x in xs) {
            val t = f + x
            c += if (abs(f) >= abs(x)) (f - t) + x else (x - t) + f
            f = t
        }
        if (c != 0.0 && c.isFinite()) f += c
        return f
    }

    /** `round(x, nd)` for a float: half to even on the exact binary value; keeps a negative zero. */
    fun round(x: Double, nd: Int): Double {
        if (!x.isFinite()) return x
        val r = BigDecimal(x).setScale(nd, RoundingMode.HALF_EVEN).toPlainString().toDouble()
        return if (r == 0.0 && (x < 0 || (x == 0.0 && 1 / x < 0))) -0.0 else r
    }

    /**
     * `round(x)` for a float: an int, half to even. Python raises on NaN and
     * infinity; so does this, and on results past a Long (never wraps).
     */
    fun roundInt(x: Double): Long {
        if (!x.isFinite()) throw ArithmeticException("cannot round $x to an integer")
        return BigDecimal(x).setScale(0, RoundingMode.HALF_EVEN).longValueExact()
    }

    /** `max()`: the first of equal values wins (it matters only for 0.0 and -0.0). */
    fun max(xs: Iterable<Double>): Double? {
        var m: Double? = null
        for (x in xs) if (m == null || x > m) m = x
        return m
    }

    /** `sum(ints) / len(ints)`: exact integer sum, one rounding. */
    fun meanOfInts(xs: List<Int>): Double? {
        if (xs.isEmpty()) return null
        val sum = xs.sumOf { it.toLong() }
        if (sum in -(1L shl 53)..(1L shl 53)) return sum.toDouble() / xs.size
        // Past 2^53 the sum itself would round: divide exactly in decimal
        // (100 digits hold any midpoint between doubles of this size) and
        // let the parser round once.
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(xs.size.toLong()), MathContext(100))
            .toString().toDouble()
    }

    fun mean(xs: List<Double>): Double? = if (xs.isEmpty()) null else sum(xs) / xs.size
}

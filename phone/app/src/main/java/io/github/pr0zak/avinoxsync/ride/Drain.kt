package io.github.pr0zak.avinoxsync.ride

/**
 * Where on a ride the battery went: a port of backend/src/avinox/drain.py,
 * which explains the method. In short: the battery is reported in whole
 * percent, so drain is measured between the moments the reading steps down,
 * short intervals are merged forward, each sample gets the rate over its
 * interval and its neighbours, and intervals are joined into ~1 mile stretches.
 */
object Drain {
    const val MIN_KM = 0.15
    const val STRETCH_KM = 1.6 // about a mile
    private const val SMOOTH = 1 // intervals either side in the per-sample rate

    private data class Interval(val a: Int, val b: Int, val drop: Int, val km: Double)

    data class Result(
        /** % per km for each sample; null where unmeasured. */
        val perKm: List<Double?>,
        /** Same keys and types as the server's JSON (Long for ints). */
        val stretches: List<LinkedHashMap<String, Any?>>,
        val measuredPct: Long,
        /** A Double, or Long 0 when nothing was measured (the server writes `0` then). */
        val measuredKm: Number,
    )

    /** Distance carried over gaps so it never steps back. */
    private fun runningDistance(distanceKm: List<Double?>): DoubleArray {
        val out = DoubleArray(distanceKm.size)
        var run = 0.0
        for ((i, v) in distanceKm.withIndex()) {
            if (v != null && v > run) run = v
            out[i] = run
        }
        return out
    }

    private fun intervals(battery: List<Int?>, dist: DoubleArray): List<Interval> {
        val steps = ArrayList<Pair<Int, Int>>() // (index, drop since previous low)
        var low: Int? = null
        for ((i, v) in battery.withIndex()) {
            if (v == null || v <= 0) continue
            if (low == null) {
                low = v
            } else if (v < low) {
                steps.add(i to (low - v))
                low = v
            }
        }
        val out = ArrayList<Interval>()
        if (steps.isEmpty()) return out
        var a0 = steps[0].first
        var pending = 0
        for ((b, drop) in steps.drop(1)) {
            pending += drop
            val km = dist[b] - dist[a0]
            if (km < MIN_KM) continue // merge forward into the next step
            out.add(Interval(a0, b, pending, km))
            a0 = b
            pending = 0
        }
        if (pending != 0 && out.isNotEmpty()) { // a last short interval joins the one before it
            val last = out.last()
            val b = steps.last().first
            out[out.size - 1] = Interval(last.a, b, last.drop + pending, dist[b] - dist[last.a])
        }
        return out
    }

    fun drain(
        t: List<Long>,
        battery: List<Int?>,
        distanceKm: List<Double?>,
        gradient: List<Double?>? = null,
        motorW: List<Double?>? = null,
        riderW: List<Double?>? = null,
        assist: List<Int?>? = null,
    ): Result {
        val n = t.size
        val dist = runningDistance(distanceKm)
        val ivs = intervals(battery, dist)
        val perKm = MutableList<Double?>(n) { null }
        for ((k, iv) in ivs.withIndex()) {
            val win = ivs.subList(maxOf(0, k - SMOOTH), minOf(ivs.size, k + SMOOTH + 1))
            val km = Py.sum(win.map { it.km })
            val rate = Py.round(win.sumOf { it.drop } / km, 3)
            for (i in iv.a..iv.b) perKm[i] = rate
        }

        // Join intervals into ~1 mi stretches; a short remainder joins the last one.
        val groups = ArrayList<MutableList<Interval>>()
        var cur = ArrayList<Interval>()
        for (iv in ivs) {
            cur.add(iv)
            if (Py.sum(cur.map { it.km }) >= STRETCH_KM) {
                groups.add(cur)
                cur = ArrayList()
            }
        }
        if (cur.isNotEmpty()) {
            if (groups.isNotEmpty() && Py.sum(cur.map { it.km }) < STRETCH_KM / 2) {
                groups.last().addAll(cur)
            } else {
                groups.add(cur)
            }
        }

        fun avg(arr: List<Double?>?, a: Int, b: Int): Double? {
            if (arr.isNullOrEmpty()) return null
            val v = arr.subList(minOf(a, arr.size), minOf(b + 1, arr.size)).filterNotNull()
            return if (v.isEmpty()) null else Py.round(Py.sum(v) / v.size, 1)
        }

        val stretches = groups.map { g ->
            val a = g.first().a
            val b = g.last().b
            val drop = g.sumOf { it.drop }
            val km = dist[b] - dist[a]
            // Most common assist level; the first seen wins a tie (Counter.most_common).
            val modes = LinkedHashMap<Int, Int>()
            assist?.let { it.subList(minOf(a, it.size), minOf(b + 1, it.size)) }
                ?.filterNotNull()?.forEach { modes.merge(it, 1, Int::plus) }
            var main: Int? = null
            var best = 0
            for ((mode, count) in modes) if (count > best) { main = mode; best = count }
            linkedMapOf<String, Any?>(
                "i0" to a.toLong(),
                "i1" to b.toLong(),
                "t0" to t[a] - t[0],
                "t1" to t[b] - t[0],
                "km0" to Py.round(dist[a], 3),
                "km1" to Py.round(dist[b], 3),
                "drop_pct" to drop.toLong(),
                "pct_per_km" to if (km > 0) Py.round(drop / km, 3) else null,
                "pct_per_h" to if (t[b] > t[a]) Py.round(drop / ((t[b] - t[a]) / 3600.0), 1) else null,
                "avg_gradient_pct" to avg(gradient, a, b),
                "avg_motor_w" to avg(motorW, a, b),
                "avg_rider_w" to avg(riderW, a, b),
                "main_assist" to main?.toLong(),
            )
        }

        val measuredKm: Number = if (ivs.isEmpty()) 0L else Py.round(Py.sum(ivs.map { it.km }), 3)
        return Result(perKm, stretches, ivs.sumOf { it.drop }.toLong(), measuredKm)
    }

    /** Drain over the samples as stored (see [RideStats.stored]). */
    fun of(stored: List<Sample>): Result = drain(
        t = stored.map { requireNotNull(it.timestamp) { "Drain.of takes stored samples (with a time)" } },
        battery = stored.map { it.batteryPct },
        distanceKm = stored.map { it.distanceKm },
        gradient = stored.map { it.gradientPct },
        motorW = stored.map { it.motorPower },
        riderW = stored.map { it.riderPower },
        assist = stored.map { it.assist },
    )
}

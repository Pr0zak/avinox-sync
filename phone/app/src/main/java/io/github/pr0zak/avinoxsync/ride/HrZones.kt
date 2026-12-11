package io.github.pr0zak.avinoxsync.ride

/**
 * Heart-rate zones: five zones as a percentage of max heart rate. A port of
 * backend/src/avinox/api/hr.py. Max HR is a setting; until it is set, the
 * highest heart rate in the stored rides stands in for it.
 */
object HrZones {
    /** Lower bound of zones 2-5 as a fraction of max HR; zone 1 is everything below 60%. */
    private val ZONE_FLOORS = doubleArrayOf(0.60, 0.70, 0.80, 0.90)

    /** bpm where zones 2..5 start. */
    fun bounds(hrMax: Int): List<Long> {
        require(hrMax > 0) { "max HR must be positive: $hrMax" }
        return ZONE_FLOORS.map { Py.roundInt(hrMax * it) }
    }

    /** Seconds (samples) in each of the five zones, for samples with a heart rate. */
    fun seconds(heartRates: List<Int?>, bounds: List<Long>): LongArray {
        require(bounds.size == 4) { "four zone bounds expected, got ${bounds.size}" }
        val out = LongArray(5)
        for (hr in heartRates) {
            if (hr == null) continue
            val zone = when {
                hr < bounds[0] -> 0
                hr < bounds[1] -> 1
                hr < bounds[2] -> 2
                hr < bounds[3] -> 3
                else -> 4
            }
            out[zone]++
        }
        return out
    }
}

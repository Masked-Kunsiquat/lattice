package com.lattice.core.data.mood

import kotlin.math.abs
import kotlin.math.round

enum class Face(val valence: Double) {
    AWFUL(-1.0),
    BAD(-0.5),
    MEH(0.0),
    GOOD(0.5),
    GREAT(1.0),
    ;

    companion object {
        fun nearest(valence: Double): Face = entries.minBy { abs(it.valence - valence) }

        /**
         * The face for a whole day: the face nearest [mean]. When [mean] is halfway between two
         * faces (within [TIE_TOLERANCE]), the one nearer [last], the day's last mood, wins; if
         * [last] is halfway too, the lower face does.
         */
        fun ofDay(mean: Double, last: Double): Face {
            val byDistance = entries.sortedBy { abs(it.valence - mean) }
            val first = byDistance[0]
            val second = byDistance[1]
            if (abs(second.valence - mean) - abs(first.valence - mean) > TIE_TOLERANCE) return first
            val toFirst = abs(first.valence - last)
            val toSecond = abs(second.valence - last)
            return when {
                abs(toFirst - toSecond) <= TIE_TOLERANCE -> if (first.valence < second.valence) first else second
                toFirst < toSecond -> first
                else -> second
            }
        }

        private const val TIE_TOLERANCE = 1e-9
    }
}

enum class EnergyStep(val energy: Double) {
    LOW(-1.0),
    OK(0.0),
    HIGH(1.0),
    ;

    companion object {
        fun nearest(energy: Double): EnergyStep = entries.minBy { abs(it.energy - energy) }
    }
}

data class Mood(val valence: Double, val energy: Double?) {
    init {
        require(valence in -1.0..1.0) { "valence out of range: $valence" }
        require(energy == null || energy in -1.0..1.0) { "energy out of range: $energy" }
    }

    companion object {
        fun fromGrid(valence: Double, energy: Double?): Mood =
            Mood(normalize(valence), energy?.let { normalize(it) })

        private fun normalize(v: Double): Double = round(v.coerceIn(-1.0, 1.0) * 100.0) / 100.0 + 0.0
    }
}

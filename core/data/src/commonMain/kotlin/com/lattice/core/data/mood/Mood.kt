package com.lattice.core.data.mood

import kotlin.math.abs
import kotlin.math.round

enum class Face(val valence: Double) {
    AWFUL(-1.0), BAD(-0.5), MEH(0.0), GOOD(0.5), GREAT(1.0);

    companion object {
        fun nearest(valence: Double): Face = entries.minBy { abs(it.valence - valence) }
    }
}

enum class EnergyStep(val energy: Double) {
    LOW(-1.0), OK(0.0), HIGH(1.0);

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

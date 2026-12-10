package uk.jenis.organiser.nativeapp

import kotlin.math.abs
import kotlin.math.sqrt

internal class SoundGate(private val ratio: Double = 3.0, private val margin: Double = 200.0) {
    var ambient = -1.0
        private set

    fun hears(samples: ShortArray, count: Int): Boolean {
        if (count <= 0) return false
        var squares = 0.0
        for (index in 0 until count) squares += samples[index].toDouble() * samples[index]
        val level = sqrt(squares / count)
        if (ambient < 0) { ambient = level; return false }
        val loud = level > maxOf(ambient * ratio, ambient + margin)
        ambient += (level - ambient) * if (loud) 0.01 else 0.05
        return loud
    }
}

internal class MotionGate(private val difference: Int = 14, private val share: Double = 0.02) {
    private var previous: IntArray? = null

    fun sees(cells: IntArray): Boolean {
        val before = previous
        previous = cells
        if (before == null || before.size != cells.size) return false
        val drift = (cells.sum() - before.sum()) / cells.size
        val changed = cells.indices.count { abs(cells[it] - before[it] - drift) > difference }
        return changed >= maxOf(2.0, cells.size * share) || abs(drift) > difference * 2
    }
}

internal const val motionColumns = 32
internal const val motionRows = 24

internal fun brightnessCells(pixel: (Int, Int) -> Int, width: Int, height: Int): IntArray {
    val cells = IntArray(motionColumns * motionRows)
    for (row in 0 until motionRows) for (column in 0 until motionColumns) {
        var total = 0
        for (step in 0 until 4) {
            val x = ((column * 4 + step) * width) / (motionColumns * 4)
            val y = ((row * 4 + (step * 2 + 1) % 4) * height) / (motionRows * 4)
            total += pixel(x, y)
        }
        cells[row * motionColumns + column] = total / 4
    }
    return cells
}

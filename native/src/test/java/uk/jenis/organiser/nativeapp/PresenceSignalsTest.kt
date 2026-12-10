package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sin

class PresenceSignalsTest {
    private fun tone(amplitude: Int) = ShortArray(1600) { (amplitude * sin(it / 5.0)).toInt().toShort() }

    @Test
    fun ignoresSteadyBackgroundNoiseButHearsASuddenSound() {
        val gate = SoundGate()
        repeat(50) { assertEquals(false, gate.hears(tone(300), 1600)) }
        assertEquals(true, gate.hears(tone(3000), 1600))
        assertEquals(false, gate.hears(tone(300), 1600))
    }

    @Test
    fun getsUsedToANoiseThatCarriesOn() {
        val gate = SoundGate()
        repeat(20) { gate.hears(tone(200), 1600) }
        repeat(600) { gate.hears(tone(1500), 1600) }
        assertEquals(false, gate.hears(tone(1500), 1600))
    }

    @Test
    fun seesSomethingMoveButNotAnEvenChangeInLight() {
        val gate = MotionGate()
        val room = IntArray(motionColumns * motionRows) { 80 + it % 7 }
        assertEquals(false, gate.sees(room))
        assertEquals(false, gate.sees(room.clone()))
        assertEquals(false, gate.sees(IntArray(room.size) { room[it] + 6 }))
        val person = IntArray(room.size) { if (it % motionColumns in 10..14) room[it] + 46 else room[it] + 6 }
        assertEquals(true, gate.sees(person))
    }

    @Test
    fun seesTheLightsComeOn() {
        val gate = MotionGate()
        gate.sees(IntArray(motionColumns * motionRows) { 10 })
        assertEquals(true, gate.sees(IntArray(motionColumns * motionRows) { 120 }))
    }

    @Test
    fun samplesEveryCellInsideThePicture() {
        val cells = brightnessCells({ x, y -> if (x in 0 until 176 && y in 0 until 144) 50 else error("outside") }, 176, 144)
        assertEquals(motionColumns * motionRows, cells.size)
        assertEquals(50, cells.max())
    }
}

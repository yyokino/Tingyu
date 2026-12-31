package local.tingyu.player.playback

import org.junit.Assert.*
import org.junit.Test

class GainPolicyTest {
    @Test fun defaultsAndReset() {
        val s = AudioSettings()
        assertTrue(s.gapless)
        assertFalse(s.normalize || s.eq || s.overlapMs > 0)
        assertEquals(1f, GainPolicy.gain(1f, 1f, 1f, null), 0f)
        assertEquals(.4f, GainPolicy.gain(.5f, 1f, 2f, 1.25f), .001f)
        assertEquals(.25f, GainPolicy.gain(.5f, 1f, .5f, null), .001f)
        assertEquals(.501f, GainPolicy.replay("-6.00 dB", ".92")!!.factor, .001f)
        assertNull(GainPolicy.replay("NaN dB", "Infinity"))
    }

    @Test fun sameMidpoint() {
        val a = FakeChannel()
        val b = FakeChannel()
        val engine = PlaybackCoordinator(a,b) { 0L }
        engine.start(listOf("A","B").map { Entry(it,it,it,200_000) },0,6000)
        a.position = 194_000
        engine.accept(PlaybackEvent.Tick)
        b.position = 1
        engine.accept(PlaybackEvent.Tick)
        engine.configure(1000,true)
        a.position = 197_000
        b.position = 3000
        engine.accept(PlaybackEvent.Tick)
        assertEquals("B",engine.current?.id)
        assertEquals(.25f,GainPolicy.gain(a.level,1f,.5f,null),.001f)
        assertEquals(.5f,GainPolicy.gain(b.level,1f,1f,null),.001f)
        engine.configure(0,true)
        assertEquals(3000L,engine.positionMs)
        a.position += 150
        b.position += 150
        engine.accept(PlaybackEvent.Tick)
        assertNull(engine.incoming)
        assertEquals(3150L,engine.positionMs)
    }
}

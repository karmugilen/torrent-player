package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import webtor.app.IntroSkip.Skip

class IntroSkipTest {
    private fun skips(vararg s: Skip) = s.fold(emptyList<Skip>()) { all, one -> IntroSkip.add(all, one) }

    @Test fun oneEpisodeIsNotEnough() {
        assertNull(IntroSkip.learn(skips(Skip(0, 5.0, 95.0))))
        assertNull(IntroSkip.learn(skips(Skip(0, 5.0, 95.0), Skip(0, 6.0, 96.0))))
    }

    @Test fun sameEndMeansAFixedIntroEvenWhenSkippedLate() {
        val intro = IntroSkip.learn(skips(Skip(0, 5.0, 95.0), Skip(1, 30.0, 92.0)))!!
        assertEquals(92.0, intro.target(1.0, 1400.0)!!, 0.0)
        assertEquals(92.0, intro.target(60.0, 1400.0)!!, 0.0)
        assertNull(intro.target(90.0, 1400.0))
        assertNull(intro.target(1.0, 60.0))
    }

    @Test fun sameLengthAtAnotherTimeJumpsByThatLength() {
        val intro = IntroSkip.learn(skips(Skip(0, 60.0, 150.0), Skip(1, 200.0, 288.0)))!!
        assertEquals(188.0, intro.target(100.0, 1400.0)!!, 0.0)
        assertNull(intro.target(10.0, 1400.0))
        assertNull(intro.target(400.0, 1400.0))
    }

    @Test fun otherSkipsAreIgnored() {
        assertNull(IntroSkip.learn(skips(Skip(0, 5.0, 95.0), Skip(1, 5.0, 15.0), Skip(2, 5.0, 900.0), Skip(3, 900.0, 990.0), Skip(4, 50.0, 30.0))))
        assertNull(IntroSkip.learn(skips(Skip(0, 5.0, 95.0), Skip(1, 300.0, 340.0))))
        // One odd skip later does not forget the intro.
        assertNotNull(IntroSkip.learn(skips(Skip(0, 5.0, 95.0), Skip(1, 5.0, 95.0), Skip(2, 300.0, 340.0))))
    }

    @Test fun findsTheOpeningInTheChapters() {
        fun chapters(vararg c: Pair<Double, String>) = c.map { PlayerGestures.Chapter(it.first, it.second) }
        // The user's episode: no names, 90 seconds from 1:47.
        val intro = IntroSkip.fromChapters(chapters(0.0 to "", 107.0 to "", 197.0 to "", 690.0 to ""), 1432.0)!!
        assertEquals(197.0, intro.target(110.0, 1432.0)!!, 0.0)
        assertNull(intro.target(50.0, 1432.0))
        assertEquals(160.0, IntroSkip.fromChapters(chapters(0.0 to "Intro", 60.0 to "Opening", 160.0 to "Part A"), 1400.0)!!.end!!, 0.0)
        assertNull(IntroSkip.fromChapters(chapters(0.0 to "", 300.0 to "", 1300.0 to "", 1390.0 to ""), 1432.0))
        assertNull(IntroSkip.fromChapters(emptyList(), 1432.0))
    }

    @Test fun survivesSaving() {
        val all = skips(Skip(0, 5.5, 95.25), Skip(3, 6.0, 96.0))
        assertEquals(all, IntroSkip.decode(IntroSkip.encode(all)))
        assertEquals(emptyList<Skip>(), IntroSkip.decode(null))
        assertEquals(emptyList<Skip>(), IntroSkip.decode("x;1,2"))
    }
}

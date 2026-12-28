package io.github.vipemee.lilypad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ParallelTest {
    @Test fun resultsComeInOrderWithNoMoreThanAskedAtOnce() {
        val now = AtomicInteger()
        val most = AtomicInteger()
        val got = ArrayList<Int>()
        inOrder((1..20).toList(), 4, { n ->
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            Thread.sleep((20L - n) % 5 * 3)
            now.decrementAndGet()
            n * 10
        }) { _, result ->
            got.add(result())
            true
        }
        assertEquals((1..20).map { it * 10 }, got)
        assertTrue("${most.get()} at once", most.get() in 2..4)
    }

    @Test fun aFailureIsThatOfItsItemAndStoppingAsksNoMore() {
        val asked = CopyOnWriteArrayList<Int>()
        val failed = ArrayList<Int>()
        inOrder((1..50).toList(), 3, { n ->
            asked.add(n)
            if (n == 2) throw IOException("two")
            n
        }) { item, result ->
            try {
                result()
            } catch (e: IOException) {
                assertEquals("two", e.message)
                failed.add(item)
            }
            item < 5
        }
        assertEquals(listOf(2), failed)
        assertTrue(asked.toString(), asked.size <= 5 + 3)
    }
}

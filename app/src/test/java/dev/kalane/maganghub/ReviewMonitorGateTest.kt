package dev.kalane.maganghub

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ReviewMonitorGateTest {
    @Test fun completeSnapshotAndApplyCannotInterleaveBetweenPeriodicAndManualChecks() {
        val type = try { Class.forName("dev.kalane.maganghub.ReviewMonitorGate") }
        catch (missing: ClassNotFoundException) { throw AssertionError("Whole monitor check serialization is missing", missing) }
        val target = type.getField("INSTANCE").get(null)
        val run = type.getMethod("run", kotlin.jvm.functions.Function0::class.java)
        val pool = Executors.newFixedThreadPool(2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)
        try {
            val first = pool.submit { run.invoke(target, {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = pool.submit {
                secondStarted.countDown()
                run.invoke(target, { secondEntered.countDown() })
            }
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            assertFalse("The second complete snapshot must wait until the first is applied", secondEntered.await(150, TimeUnit.MILLISECONDS))
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
            assertEquals(0L, secondEntered.count)
        } finally { release.countDown(); pool.shutdownNow() }
    }
}

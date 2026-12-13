package ru.myfit.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Токен-бакет ВкусВилла (ТЗ §6.3: 60/мин = 0.9 req/s с запасом). Тесты
 * считают только арифметику насыщения — без реальных ожиданий на секунды.
 */
class TokenBucketTest {

    @Test
    fun `первый запрос проходит сразу`() {
        val bucket = TokenBucketRateLimiter(permitsPerSecond = 0.9)
        assertTrue(bucket.tryAcquire())
    }

    @Test
    fun `второй немедленный запрос отклоняется — 60 мин`() {
        val bucket = TokenBucketRateLimiter(permitsPerSecond = 0.9)
        assertTrue(bucket.tryAcquire())
        assertFalse("бакет пуст сразу после взятия", bucket.tryAcquire())
    }

    @Test
    fun `насыщение со временем восстанавливает разрешение`() {
        // 20 req/s для скорости теста: через ~120 мс набегает ≥1 пермит.
        val bucket = TokenBucketRateLimiter(permitsPerSecond = 20.0)
        assertTrue(bucket.tryAcquire())
        assertFalse(bucket.tryAcquire())
        Thread.sleep(120)
        assertTrue(bucket.tryAcquire())
    }

    @Test
    fun `permits не переполняются выше max`() {
        val bucket = TokenBucketRateLimiter(permitsPerSecond = 1000.0, maxPermits = 3.0)
        Thread.sleep(50) // насыщение с запасом
        assertTrue(bucket.tryAcquire())
        assertTrue(bucket.tryAcquire())
        assertTrue(bucket.tryAcquire())
        assertFalse("сверху накапало больше maxPermits", bucket.tryAcquire())
    }

    @Test
    fun `acquire блокирует но завершается`() {
        val bucket = TokenBucketRateLimiter(permitsPerSecond = 50.0)
        val started = System.nanoTime()
        bucket.acquire() // сразу
        bucket.acquire() // ждёт ~20 мс
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("второй acquire подождал: ${elapsedMs}мс", elapsedMs >= 5)
        assertTrue("но не завис", elapsedMs < 5_000)
    }

    @Test
    fun `конфиг ВкусВилла — 0_9 req_s`() {
        // Контракт §6.3: 60/мин = 1.0 req/s; берём 0.9 с запасом.
        val vv = TokenBucketRateLimiter(permitsPerSecond = 0.9)
        assertTrue(vv.tryAcquire())
        assertFalse(vv.tryAcquire())
    }
}

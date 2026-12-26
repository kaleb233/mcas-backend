package com.mcas.server

import com.mcas.core.api.FoodInput
import com.mcas.core.api.MealInput
import com.mcas.core.service.FindingsService
import java.time.Instant
import java.time.ZoneId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** What was found is kept as long as it is true, and no longer: each result holds all the data it was made from. */
class FindingsCacheTest {
    private val hour = 3_600_000L

    private fun Services.meal(at: Long, food: String) {
        val date = Instant.ofEpochMilli(at).atZone(ZoneId.of("Europe/Berlin")).toLocalDate()
        entries.createMeal(MealInput(date.toString(), at, foodIds = listOf(food)))
    }

    private fun Services.foods() = findings.triggers(findings.params(null, null)).candidates.sumOf { it.exposures }

    private fun FindingsService.kept(): Int = (javaClass.getDeclaredField("cache").apply { isAccessible = true }.get(this) as Map<*, *>).size

    @Test
    fun `a result is kept until something changes or ten minutes are over, and what is out of date goes`() {
        val clock = TestClock()
        withServices(clock) { services, _ ->
            val food = services.entries.createFood(FoodInput("Reis")).id
            services.meal(clock.now(), food)
            val params = services.findings.params(null, null)
            val first = services.findings.triggerReport(params)
            assertSame(first, services.findings.triggerReport(params))
            for (window in listOf("0-2", "2-8", "0-24")) services.findings.triggers(services.findings.params(null, null, window))
            assertEquals(4, services.findings.kept())
            clock.advance(1_000)
            services.meal(clock.now(), food)
            val second = services.findings.triggerReport(params)
            assertNotSame(first, second)
            assertEquals(1, services.findings.kept(), "the four of before are of no use any more")
            clock.advance(10 * 60_000)
            assertNotSame(second, services.findings.triggerReport(params))
        }
    }

    @Test
    fun `after a restored backup the same number of changes is not the same data`() {
        val clock = TestClock()
        withServices(clock) { services, _ ->
            val food = services.entries.createFood(FoodInput("Reis")).id
            services.meal(clock.now(), food)
            val backup = services.backups.resolve(services.backups.create("manual").name)
            clock.advance(1_000)
            services.meal(clock.now(), food)
            assertEquals(2, services.foods())
            services.backups.restore(backup)
            assertEquals(1, services.foods())
            // As many changes as before the backup was restored, but another one.
            clock.advance(1_000)
            services.entries.createFood(FoodInput("Hafer"))
            assertEquals(1, services.foods())
        }
    }

    @Test
    fun `a clock that was set back makes nothing last longer, and a diary may lie ahead of it`() {
        val clock = TestClock()
        withServices(clock) { services, _ ->
            val food = services.entries.createFood(FoodInput("Reis")).id
            services.meal(clock.now(), food)
            val params = services.findings.params(null, null)
            val ahead = services.findings.triggerReport(params)
            clock.advance(-hour)
            assertNotSame(ahead, services.findings.triggerReport(params))
            // Begun just after midnight, seen from further west: the first entry is one of tomorrow.
            clock.advance(-48 * hour)
            val today = services.findings.params(null, null)
            assertEquals(today.from, today.to)
            assertEquals(emptyList(), services.findings.triggers(today).candidates)
        }
    }
}

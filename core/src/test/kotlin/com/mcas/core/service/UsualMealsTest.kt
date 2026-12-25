package com.mcas.core.service

import com.mcas.core.service.UsualMeals.Item
import kotlin.test.Test
import kotlin.test.assertEquals

class UsualMealsTest {
    private fun at(hour: Int, minute: Int = 0) = (hour * 60L + minute) * 60_000

    private val breakfast = Item("breakfast", at(8), snack = false)
    private val second = Item("second breakfast", at(10), snack = true)
    private val dinner = Item("dinner", at(18, 30), snack = false)

    @Test
    fun `a meal around the time of a usual one stands for it`() {
        fun entry(hour: Int, minute: Int = 0, snack: Boolean = false) = UsualMeals.around(listOf(breakfast), listOf(Item("entry", at(hour, minute), snack)))
        assertEquals(mapOf("breakfast" to "entry"), entry(9, 30))
        assertEquals(mapOf("breakfast" to "entry"), entry(6))
        assertEquals(emptyMap(), entry(5, 59), "more than two hours before")
        assertEquals(emptyMap(), entry(10, 1), "more than two hours after")
        assertEquals(emptyMap(), entry(8, 30, snack = true), "an apple is no breakfast")
        assertEquals(mapOf("second breakfast" to "entry"), UsualMeals.around(listOf(second), listOf(Item("entry", at(10), snack = false))), "but a meal does for a snack")
    }

    @Test
    fun `each entry stands for one usual meal, the closest`() {
        val usual = listOf(breakfast, second, dinner)
        assertEquals(mapOf("second breakfast" to "e1"), UsualMeals.around(usual, listOf(Item("e1", at(9, 10), snack = false))))
        assertEquals(
            mapOf("breakfast" to "e1", "second breakfast" to "e2", "dinner" to "e3"),
            UsualMeals.around(usual, listOf(Item("e3", at(20), false), Item("e2", at(10, 30), true), Item("e1", at(9, 10), false))),
        )
        // Two entries close to the same usual meal: one is enough.
        assertEquals(mapOf("dinner" to "e2"), UsualMeals.around(listOf(dinner), listOf(Item("e1", at(17), false), Item("e2", at(18, 40), false))))
    }
}

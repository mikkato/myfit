package ru.myfit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Хранение целей ккал/затрат в SettingsKv-ключах (Поправки v1.3 §B-1):
 * null = ключ удалён, битое значение читается null, ключи заморожены.
 * Map-фейк [GoalsKv] — паттерн host-тестов SyncKv (без Android-контекста).
 */
class ProfileGoalsTest {

    private class FakeKv : GoalsKv {
        val map = mutableMapOf<String, String?>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    @Test
    fun `empty storage reads nulls`() {
        val goals = ProfileGoals(FakeKv())
        assertNull(goals.targetKcal())
        assertNull(goals.targetBurnKcal())
    }

    @Test
    fun `set round-trips and null clears the key`() {
        val kv = FakeKv()
        val goals = ProfileGoals(kv)
        goals.setTargetKcal(1850)
        goals.setTargetBurnKcal(620)
        assertEquals(1850, goals.targetKcal())
        assertEquals(620, goals.targetBurnKcal())
        assertEquals(
            setOf(ProfileGoals.KEY_GOAL_KCAL, ProfileGoals.KEY_GOAL_BURN_KCAL),
            kv.map.keys,
        )
        goals.setTargetKcal(null)
        assertNull(goals.targetKcal())
        assertFalse("null удаляет ключ", kv.map.containsKey(ProfileGoals.KEY_GOAL_KCAL))
        assertEquals(620, goals.targetBurnKcal()) // сосед не задет
    }

    @Test
    fun `corrupted value reads null`() {
        val kv = FakeKv()
        kv.map[ProfileGoals.KEY_GOAL_KCAL] = "не число"
        kv.map[ProfileGoals.KEY_GOAL_BURN_KCAL] = "  "
        val goals = ProfileGoals(kv)
        assertNull(goals.targetKcal())
        assertNull(goals.targetBurnKcal())
    }

    @Test
    fun `codec helpers are null-tolerant`() {
        assertEquals("1850", ProfileGoals.encodeKcal(1850))
        assertNull(ProfileGoals.encodeKcal(null))
        assertEquals(1850, ProfileGoals.decodeKcal(" 1850 "))
        assertNull(ProfileGoals.decodeKcal(null))
        assertNull(ProfileGoals.decodeKcal(""))
        assertNull(ProfileGoals.decodeKcal("18.5"))
    }

    @Test
    fun `keys are the frozen settings keys`() {
        assertEquals("goal_kcal_override_kcal", ProfileGoals.KEY_GOAL_KCAL)
        assertEquals("goal_burn_override_kcal", ProfileGoals.KEY_GOAL_BURN_KCAL)
    }
}

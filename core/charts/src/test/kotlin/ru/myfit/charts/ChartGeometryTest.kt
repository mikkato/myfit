package ru.myfit.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Хост-тесты геометрии (§9 ChartGeometryTest): slotX/barRect — границы
 * слотов, hitIndex — бин-поиск на 1000 точках и за краями, bar/stack —
 * слоты без значений не сдвигают соседей, 365 недель.
 */
class ChartGeometryTest {

    // ── slotX ───────────────────────────────────────────────────────────────

    @Test fun slotX_first_last_center() {
        val g = ChartGeometry(slotCount = 5, widthPx = 400f, heightPx = 100f)
        assertEquals(0f, g.slotX(0), 1e-4f)
        assertEquals(400f, g.slotX(4), 1e-4f)
        assertEquals(200f, g.slotX(2), 1e-4f)
    }

    @Test fun slotX_single_slot_centered() {
        val g = ChartGeometry(slotCount = 1, widthPx = 300f, heightPx = 100f)
        assertEquals(150f, g.slotX(0), 1e-4f)
    }

    // ── hitIndex (бин-поиск, границы) ───────────────────────────────────────

    @Test fun hitIndex_1000_points_boundaries() {
        val g = ChartGeometry(slotCount = 1000, widthPx = 999f, heightPx = 100f)
        // слот i ровно на x=i
        for (i in listOf(0, 1, 499, 500, 998, 999)) assertEquals(i, g.hitIndex(i.toFloat()))
        // ровно посередине между слотами — ближайший (tie -> lo, i.e. меньший)
        assertEquals(100, g.hitIndex(100.5f))
        assertEquals(101, g.hitIndex(100.51f))
        assertEquals(99, g.hitIndex(99.49f))
    }

    @Test fun hitIndex_outside_clamps_to_nearest() {
        val g = ChartGeometry(slotCount = 1000, widthPx = 999f, heightPx = 100f)
        assertEquals(0, g.hitIndex(-500f))     // тап за левым краем -> первый
        assertEquals(999, g.hitIndex(1234f))   // за правым -> последний
    }

    @Test fun hitIndex_small_counts() {
        assertEquals(-1, ChartGeometry(0, 100f, 50f).hitIndex(10f))
        assertEquals(0, ChartGeometry(1, 100f, 50f).hitIndex(99f))
        val g2 = ChartGeometry(2, 100f, 50f)
        assertEquals(0, g2.hitIndex(10f))
        assertEquals(1, g2.hitIndex(90f))
    }

    // ── barRect ─────────────────────────────────────────────────────────────

    @Test fun barRect_centered_on_slot_and_empty_slot_does_not_shift() {
        val g = ChartGeometry(slotCount = 5, widthPx = 400f, heightPx = 100f)
        val r2 = g.barRect(index = 2, topPx = 40f, barWidthPx = 20f)
        assertEquals(190f, r2.x, 1e-4f)  // slotX(2)=200, минус половина ширины
        assertEquals(40f, r2.y, 1e-4f)
        assertEquals(60f, r2.h, 1e-4f)   // низ — базовая линия (height)
        val r3 = g.barRect(index = 3, topPx = 10f, barWidthPx = 20f)
        assertEquals(290f, r3.x, 1e-4f)  // slotX(3)=300 — слот 2 пустой, слот 3 не сдвинут
    }

    @Test fun barRect_group_of_two_bars_symmetric() {
        val g = ChartGeometry(slotCount = 3, widthPx = 200f, heightPx = 100f)
        val bw = 10f
        val a = g.barRect(1, 0f, bw, barOrdinal = 0, barsPerSlot = 2, gapPx = 2f)
        val b = g.barRect(1, 0f, bw, barOrdinal = 1, barsPerSlot = 2, gapPx = 2f)
        val center = g.slotX(1)
        assertEquals(a.x + bw + 2f, b.x, 1e-4f)                     // зазор gap
        assertEquals(center, (a.x + a.w / 2f + b.x + b.w / 2f) / 2f, 1e-4f) // группа центрирована
    }

    // ── stackLayout ─────────────────────────────────────────────────────────

    @Test fun stackLayout_bottom_up_order() {
        // порядок снизу вверх: глубокий(60) -> лёгкий(120) -> REM(40) -> бодрств(5)
        val segs = ChartGeometry.stackLayout(listOf(60.0, 120.0, 40.0, 5.0))
        assertEquals(4, segs.size)
        assertEquals(0.0, segs[0].from, 1e-9)
        assertEquals(60.0, segs[0].to, 1e-9)
        assertEquals(60.0, segs[1].from, 1e-9)
        assertEquals(180.0, segs[1].to, 1e-9)
        assertEquals(180.0, segs[2].from, 1e-9)
        assertEquals(220.0, segs[2].to, 1e-9)
        assertEquals(220.0, segs[3].from, 1e-9)
        assertEquals(225.0, segs[3].to, 1e-9)
        assertTrue(segs.none { it.hatched })
    }

    @Test fun stackLayout_null_stage_hatched_stub() {
        // глубокий есть, лёгкий NULL при известном итоговом -> штриховка
        val segs = ChartGeometry.stackLayout(listOf(60.0, null), totalOverride = 100.0)
        assertEquals(2, segs.size)
        assertEquals(60.0, segs[0].to, 1e-9)
        assertEquals(60.0, segs[1].from, 1e-9)
        assertEquals(100.0, segs[1].to, 1e-9)
        assertTrue(segs[1].hatched)
    }

    @Test fun stackLayout_all_null_one_hatched_block() {
        val segs = ChartGeometry.stackLayout(listOf(null, null, null), totalOverride = 300.0)
        assertEquals(1, segs.size)
        assertEquals(0.0, segs[0].from, 1e-9)
        assertEquals(300.0, segs[0].to, 1e-9)
        assertTrue(segs[0].hatched)
    }

    @Test fun stackLayout_no_total_no_hatch() {
        val segs = ChartGeometry.stackLayout(listOf(null, 10.0, null))
        assertEquals(1, segs.size)
        assertEquals(1, segs[0].index)
    }

    // ── 365 недель ──────────────────────────────────────────────────────────

    @Test fun weekly_365_geometry_hit_and_slots() {
        val days = TrendMath.weeklyAggregate(
            TrendMath.binByDay("2026-01-01", "2026-12-31", emptyMap()),
        )
        val g = ChartGeometry(days.size, 1050f, 168f)
        assertEquals(0, g.hitIndex(0f))
        assertEquals(days.size - 1, g.hitIndex(1050f))
        // середина любого слота возвращается своим индексом
        for (i in listOf(0, 13, 26, days.size / 2, days.size - 1)) {
            assertEquals(i, g.hitIndex(g.slotX(i)))
        }
    }
}

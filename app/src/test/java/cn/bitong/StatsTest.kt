package cn.bitong

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class StatsTest {
    private val p = Plan("Test","USDT",BigDecimal(1000),LocalDate.of(2024,1,1),
        Period.DAY,3,Mode.FIXED,50,BigDecimal(1))

    private fun plan(vararg pnl: Int) = p.copy(entries = pnl.map { Entry(BigDecimal(it)) })

    @Test fun drawdownAndStreaks() {
        val s = plan(100, -50, -30, 200).report().stats()
        assertEquals(0, BigDecimal(80).compareTo(s.maxDrawdown))
        assertEquals(80.0 / 1100, s.maxDrawdownRate, 1e-12)
        assertEquals(1, s.longestWin)
        assertEquals(2, s.longestLoss)
        assertEquals(1, s.streak)
        assertEquals(0, s.drawdown.signum())
        assertEquals(2, s.wins)
        assertEquals(.5, s.winRate, 0.0)
        assertEquals(0, BigDecimal(150).compareTo(s.avgWin))
        assertEquals(0, BigDecimal(-40).compareTo(s.avgLoss))
        assertEquals(3.75, s.payoff!!, 1e-12)
        assertEquals(3.75, s.profitFactor!!, 1e-12)
        assertEquals(0, BigDecimal(55).compareTo(s.expectancy))
    }

    @Test fun noLossesHasNoRatio() {
        val s = plan(10, 20).report().stats()
        assertNull(s.payoff)
        assertNull(s.profitFactor)
    }

    @Test fun tradeGroups() {
        val e = Entry(BigDecimal("9"), trades = listOf(
            Trade("BTC-USDT", Side.LONG, BigDecimal(10), BigDecimal(1), "突破"),
            Trade("ETH-USDT", Side.SHORT, BigDecimal(-5), BigDecimal(0), "追单", followed = false),
            Trade("BTC-USDT", Side.SHORT, BigDecimal(5), BigDecimal(0), "突破")))
        val s = p.copy(entries = listOf(e)).report().stats()
        assertEquals(3, s.tradeCount)
        assertEquals(0, BigDecimal(1).compareTo(s.fees))
        assertEquals("BTC-USDT", s.pairs.first().name)
        assertEquals(2, s.pairs.first().wins)
        assertEquals(1, s.broken.count)
        assertEquals(0, BigDecimal(14).compareTo(s.followed.net))
        assertEquals(listOf("突破","追单"), s.tags.map { it.name })
    }

    @Test fun alertsFollowRules() {
        val ruled = plan(100, -10, -10, -60).copy(streakLimit = 3, lossLimit = BigDecimal(5), drawdownLimit = BigDecimal(5))
        val alerts = ruled.report().alerts()
        assertEquals(3, alerts.size)
        assertTrue(alerts[0].contains("连续亏损 3 期"))
        assertTrue(alerts[2].contains("第 4 期"))
        assertTrue(plan(100, -10).copy(streakLimit = 3).report().alerts().isEmpty())
        val stop = ruled.stopLine(ruled.report().balance)!!
        assertEquals(0, BigDecimal(46).compareTo(stop))
    }

    @Test fun remindersFindDuePeriods() {
        val today = LocalDate.of(2024,1,3)
        val due = Reminder.due(listOf(plan(1, 1), plan(1, 1, 1), plan(1, 1).copy(archived = true)), today)
        assertEquals(1, due.size)
        assertEquals(0L, due.single().second)
        assertEquals(1L, Reminder.due(listOf(plan(1)), today).single().second)
    }
}

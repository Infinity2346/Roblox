package com.mrtt.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockRulesTest {
    @Test
    fun parsesHostsAdblockAndDomainSetFormats() {
        assertEquals("ads.example.com", ListParser.parse("0.0.0.0 ads.example.com"))
        assertNull(ListParser.parse("127.0.0.1 localhost"))
        assertEquals("+.tracker.net", ListParser.parse("||tracker.net^"))
        assertEquals("+.tracker.net", ListParser.parse("||tracker.net^\$third-party"))
        assertNull(ListParser.parse("||tracker.net^\$domain=a.com"))
        assertEquals("+.metrics.ru", ListParser.parse("+.metrics.ru"))
        assertEquals("exact.example.org", ListParser.parse("exact.example.org"))
        assertEquals("+.wild.example.org", ListParser.parse("wild.example.org", wildcardPlain = true))
        assertEquals("+.clash.example", ListParser.parse("DOMAIN-SUFFIX,clash.example"))
        assertNull(ListParser.parse("# comment"))
        assertNull(ListParser.parse("1.2.3.4"))
    }

    @Test
    fun appModesLegacyAndEffective() {
        val parsed = AppModes.parse("""{"a":"direct_adblock","b":"tunnel"}""")
        assertEquals(AppModes.ADBLOCK, parsed["a"])
        assertEquals(AppModes.DIRECT, AppModes.effective("x", setOf("x"), false, emptyMap()))
        assertEquals(AppModes.TUNNEL_ADBLOCK, AppModes.effective("x", setOf("x"), true, emptyMap()))
        assertNull(AppModes.effective("y", setOf("x"), false, emptyMap()))
    }

    @Test
    fun routingPlanSplitsApps() {
        val modes = mapOf("vpn" to AppModes.TUNNEL, "ad" to AppModes.ADBLOCK, "d" to AppModes.DIRECT)
        val plan = AppRouting.buildTunnelPlan(setOf("ad", "d"), false, modes) { true }
        assertEquals(setOf("ad", "d"), plan.disallowed)
        assertEquals(DnsPolicyKind.PER_APP, plan.dnsPolicy)
        assertEquals(setOf("vpn"), plan.dnsExempt)
        assertTrue(plan.allowed == null)
        val white = AppRouting.buildTunnelPlan(setOf("vpn"), true, mapOf("vpn" to AppModes.TUNNEL)) { true }
        assertEquals(DnsPolicyKind.NONE, white.dnsPolicy)
        assertFalse(white.allowed.isNullOrEmpty())
    }
}

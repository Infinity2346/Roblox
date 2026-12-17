package com.mrtt.client

import org.junit.Assert.assertEquals
import org.junit.Test

class BypassRulesCapacityTest {
    @Test
    fun preservesDomainListsLargerThanPreviousThousandRuleLimit() {
        val input = (1..1_500).joinToString("\n") { "host$it.example" }

        val parsed = BypassRoutes.parseRules(input)
        val savedRules = BypassRoutes.limitRules(parsed)

        assertEquals(1_500, savedRules.size)
        assertEquals("host1500.example", savedRules.last())
    }
}

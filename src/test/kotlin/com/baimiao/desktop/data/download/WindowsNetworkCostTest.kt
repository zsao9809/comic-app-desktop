package com.baimiao.desktop.data.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowsNetworkCostTest {
    @Test
    fun `unrestricted cost is unmetered and restrictive flags are metered`() {
        assertTrue(WindowsNetworkCost.isUnmeteredCost(WindowsNetworkCost.NLM_CONNECTION_COST_UNRESTRICTED))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(0))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(WindowsNetworkCost.NLM_CONNECTION_COST_FIXED))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(WindowsNetworkCost.NLM_CONNECTION_COST_VARIABLE))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(1 or WindowsNetworkCost.NLM_CONNECTION_COST_OVERDATALIMIT))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(1 or WindowsNetworkCost.NLM_CONNECTION_COST_APPROACHINGDATALIMIT))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(1 or WindowsNetworkCost.NLM_CONNECTION_COST_ROAMING))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(1 or WindowsNetworkCost.NLM_CONNECTION_COST_CONGESTED))
        assertFalse(WindowsNetworkCost.isUnmeteredCost(-1))
    }
}

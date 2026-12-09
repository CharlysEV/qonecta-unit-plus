package com.headqlink.unit.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeStatusRefreshTest {
    private val searching = BridgeState.Snapshot(phase = BridgeState.Phase.PAIRING, detail = "Suche Fahrzeug zum Koppeln…")
    private val connecting = BridgeState.Snapshot(phase = BridgeState.Phase.CONNECTING, transport = "Wi-Fi", detail = "Verbinde über Wi-Fi…")

    @Test fun searchCycleOnlyChangesTexts() {
        assertTrue(BridgeStatusRefresh.onlyTextsChange(searching, connecting))
        assertTrue(BridgeStatusRefresh.onlyTextsChange(connecting, searching))
        assertTrue(BridgeStatusRefresh.onlyTextsChange(searching, searching.copy(detail = "Wähle oben das Fahrzeug-Bluetooth…")))
    }

    @Test fun connectedOrStoppedRepaints() {
        assertFalse(BridgeStatusRefresh.onlyTextsChange(connecting, connecting.copy(phase = BridgeState.Phase.CONNECTED)))
        assertFalse(BridgeStatusRefresh.onlyTextsChange(searching, searching.copy(phase = BridgeState.Phase.STOPPED)))
        assertFalse(BridgeStatusRefresh.onlyTextsChange(null, searching))
    }

    @Test fun blankDetailOrNewCarRepaints() {
        assertFalse(BridgeStatusRefresh.onlyTextsChange(searching, searching.copy(detail = "")))
        assertFalse(BridgeStatusRefresh.onlyTextsChange(searching, connecting.copy(carName = "C10")))
        assertFalse(BridgeStatusRefresh.onlyTextsChange(searching, connecting.copy(otaInProgress = true)))
    }
}

package com.headqlink.unit.companion

/**
 * #122: which bridge state changes only need the texts of the state card, not a repaint of the whole screen.
 * While pairing or searching, the bridge cycles SEARCHING / PAIRING → CONNECTING → back every few seconds; a full
 * repaint each time made the screen jump and threw away the PIN field with its keyboard.
 */
object BridgeStatusRefresh {
    private val BUSY = setOf(BridgeState.Phase.SEARCHING, BridgeState.Phase.PAIRING, BridgeState.Phase.CONNECTING)

    fun onlyTextsChange(prev: BridgeState.Snapshot?, next: BridgeState.Snapshot): Boolean {
        if (prev == null) return false
        if (prev.phase !in BUSY || next.phase !in BUSY) return false
        if (prev.detail.isBlank() || next.detail.isBlank()) return false
        return prev.carName == next.carName &&
            prev.carAppVersion == next.carAppVersion &&
            prev.carVersionCode == next.carVersionCode &&
            prev.otaInProgress == next.otaInProgress &&
            prev.otaStatusMessage == next.otaStatusMessage &&
            prev.otaLastOk == next.otaLastOk
    }
}

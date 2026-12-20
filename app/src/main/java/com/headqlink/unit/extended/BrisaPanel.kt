package com.headqlink.unit.extended

internal object BrisaPanel {
    fun blue(night: Boolean) = if (night) 0xFF75B6FF.toInt() else 0xFF005FCC.toInt()

    fun applyPalette(night: Boolean) = with(PanelFormat) {
        BG = if (night) 0xFF0B1017.toInt() else 0xFFF2F4F7.toInt()
        RAIL_BG = if (night) 0xFA111A25.toInt() else 0xFAFFFFFF.toInt()
        RAIL_DIVIDER = if (night) 0x28FFFFFF else 0x18101828
        SURFACE = if (night) 0xFF18212C.toInt() else 0xFFFFFFFF.toInt()
        SURFACE_HI = if (night) 0xFF223042.toInt() else 0xFFE9EFF7.toInt()
        SURFACE_TOP = if (night) 0xFF2C3D53.toInt() else 0xFFDCEBFF.toInt()
        OUTLINE = if (night) 0xFF485768.toInt() else 0xFFA3B0BF.toInt()
        EDGE = OUTLINE
        TEXT = if (night) 0xFFF5F7FA.toInt() else 0xFF101828.toInt()
        DIM = if (night) 0xFFBFCCDC.toInt() else 0xFF405168.toInt()
        FAINT = if (night) 0xFFAABBD0.toInt() else 0xFF526178.toInt()
        MUTED = FAINT
        TAB_ACTIVE_BG = ACCENT
        TAB_ACTIVE_TEXT = PanelLook.onAccent
        AMBER = if (night) 0xFFFFBD68.toInt() else 0xFF914600.toInt()
        RED = if (night) 0xFFFF8190.toInt() else 0xFFB52034.toInt()
    }
}

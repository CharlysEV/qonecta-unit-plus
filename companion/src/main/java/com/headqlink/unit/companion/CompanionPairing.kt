package com.headqlink.unit.companion

/** Decisiones del emparejamiento por QR, sin Android: se prueban en el PC. */
object CompanionPairing {
    /**
     * ¿El QR es de otro coche distinto del guardado? Lo seguro es la huella de la clave del puente (cada coche tiene
     * la suya): si están las dos y no coinciden, es otro coche. Sin huella, por el nombre Bluetooth (sin mayúsculas,
     * y vale que uno contenga al otro, porque el móvil a veces lo guarda más largo). Sin coche guardado no es «otro».
     */
    fun isOtherCar(savedName: String?, qrName: String?, savedKey: String? = null, qrKey: String? = null): Boolean {
        val sk = savedKey?.trim().orEmpty()
        val qk = qrKey?.trim().orEmpty()
        if (sk.isNotEmpty() && qk.isNotEmpty()) return !sk.equals(qk, ignoreCase = true)
        val saved = savedName?.trim()?.lowercase().orEmpty()
        val qr = qrName?.trim()?.lowercase().orEmpty()
        if (saved.isEmpty() || qr.isEmpty()) return false
        return !(saved == qr || saved.contains(qr) || qr.contains(saved))
    }
}

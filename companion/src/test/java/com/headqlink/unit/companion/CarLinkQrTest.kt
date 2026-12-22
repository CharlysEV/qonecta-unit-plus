package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarLinkQrTest {
    @Test
    fun theCarLinkQrOpensTheAccountPage() {
        assertEquals("https://qonecta.app/cuenta?link=ABCD-1234", CarLinkQr.linkUrl("https://qonecta.app/?link=ABCD-1234"))
        assertEquals("https://qonecta.app/cuenta?link=AB12-CD34", CarLinkQr.linkUrl(" https://www.qonecta.app/cuenta?x=1&link=ab12-cd34 "))
    }

    @Test
    fun anythingElseIsNotACarLink() {
        assertNull(CarLinkQr.linkUrl("http://qonecta.app/?link=ABCD-1234"))
        assertNull(CarLinkQr.linkUrl("https://qonecta.app.evil.com/?link=ABCD-1234"))
        assertNull(CarLinkQr.linkUrl("https://qonecta.app/?link=ABC123"))
        assertNull(CarLinkQr.linkUrl("https://qonecta.app/"))
        assertNull(CarLinkQr.linkUrl("QU1:something"))
    }
}

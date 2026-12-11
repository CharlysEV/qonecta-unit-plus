package com.headqlink.unit.bridgehost

import android.webkit.WebViewClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #143: a page refused at once by the phone's gateway, as opposed to a slow or missing site. */
class PhoneInternetRouteWebTest {
    @Test
    fun recognisesTheGatewayShuttingTheDoor() {
        // Seen in the report: ERR_EMPTY_RESPONSE (-1) and ERR_CONNECTION_RESET (-6) after 0-1 ms.
        assertTrue(PhoneInternetRoute.webViewGatewayRefusal(WebViewClient.ERROR_UNKNOWN, 0))
        assertTrue(PhoneInternetRoute.webViewGatewayRefusal(WebViewClient.ERROR_CONNECT, 1))
        // A site that doesn't exist, or a slow one, is not the gateway's fault.
        assertFalse(PhoneInternetRoute.webViewGatewayRefusal(WebViewClient.ERROR_HOST_LOOKUP, 50))
        assertFalse(PhoneInternetRoute.webViewGatewayRefusal(WebViewClient.ERROR_TIMEOUT, 20_000))
        assertFalse(PhoneInternetRoute.webViewGatewayRefusal(WebViewClient.ERROR_CONNECT, 9_000))
        // Without the phone's gateway in use nothing changes.
        assertFalse(PhoneInternetRoute.onWebPageFailed(WebViewClient.ERROR_CONNECT, 0))
    }
}

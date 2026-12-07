package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Ruta search box reads Photon's answer (06/12/2026: streets and nearest Talavera first). */
class GeocodeParseTest {
    private val body = """
        {"type":"FeatureCollection","features":[
         {"geometry":{"coordinates":[-4.83,39.96]},"properties":{"name":"Talavera de la Reina","county":"Toledo","country":"España"}},
         {"geometry":{"coordinates":[-4.82,39.95]},"properties":{"name":"Calle Entrada de San Juan","city":"Talavera de la Reina","county":"Toledo","country":"España"}},
         {"geometry":{"coordinates":[-3.70,40.35]},"properties":{"street":"Calle de Albares de la Ribera","housenumber":"3","city":"Madrid","state":"Comunidad de Madrid","country":"España"}},
         {"geometry":{"coordinates":[]},"properties":{"name":"sin coordenadas"}}
        ]}
    """.trimIndent()

    @Test
    fun photonPlacesKeepOrderAndReadableLabels() {
        val pts = GeocodeParse.photon(body)
        assertEquals(3, pts.size)
        assertEquals("Talavera de la Reina, Toledo, España", pts[0].label)
        assertEquals("Calle Entrada de San Juan, Talavera de la Reina, Toledo", pts[1].label)
        assertEquals("Calle de Albares de la Ribera 3, Madrid, Comunidad de Madrid", pts[2].label)
        assertEquals(39.96, pts[0].lat, 1e-9)
        assertEquals(-4.83, pts[0].lon, 1e-9)
    }

    @Test
    fun brokenAnswersGiveNothing() {
        assertTrue(GeocodeParse.photon("no json").isEmpty())
        assertTrue(GeocodeParse.photon("{\"message\":\"error\"}").isEmpty())
    }
}

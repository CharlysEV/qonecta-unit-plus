package com.headqlink.unit.extended

import com.andrerinas.openheadunit.aap.AaP2pChannelMemory
import com.andrerinas.openheadunit.aap.NativeHandoffPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.extended.plus.PlusAdBlocker
import com.headqlink.unit.extended.plus.PlusDgtTrafficEngine
import com.headqlink.unit.extended.plus.PlusEpgEngine
import com.headqlink.unit.extended.plus.PlusHomeAssistantView
import com.headqlink.unit.extended.plus.PlusLyricsEngine
import com.headqlink.unit.extended.plus.PlusNowPlayingBus
import com.headqlink.unit.extended.plus.PlusRadioController
import com.headqlink.unit.extended.plus.PlusTvView
import com.headqlink.unit.extended.plus.PlusWeatherBus
import com.headqlink.unit.extended.plus.PvpcEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlusFeaturesTest {

    private fun locateAppFile(relativePath: String): File =
        listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath")

    @Test
    fun evRouteEnergyRespectsClimbRegenAndChargeStopThreshold() {
        val flat = EvRouteEngine.estimateEvEnergy(
            distanceKm = 200.0, durationMin = 130.0, climbM = 0.0, descentM = 0.0,
            startSocPct = 80.0, nominalBatteryKwh = 69.9, exteriorTempC = 20.0,
        )
        val uphill = EvRouteEngine.estimateEvEnergy(
            distanceKm = 200.0, durationMin = 130.0, climbM = 1200.0, descentM = 0.0,
            startSocPct = 80.0, nominalBatteryKwh = 69.9, exteriorTempC = 20.0,
        )
        val downhill = EvRouteEngine.estimateEvEnergy(
            distanceKm = 200.0, durationMin = 130.0, climbM = 0.0, descentM = 1200.0,
            startSocPct = 80.0, nominalBatteryKwh = 69.9, exteriorTempC = 20.0,
        )
        assertTrue("Uphill must consume more kWh than flat", uphill.totalKwh > flat.totalKwh + 5.0)
        assertTrue("Downhill must recover energy via regen", downhill.totalKwh < flat.totalKwh - 2.0)
        assertFalse("80% over 200 km flat should reach without stop", flat.needsChargeStop)

        val longTrip = EvRouteEngine.estimateEvEnergy(
            distanceKm = 460.0, durationMin = 260.0, climbM = 900.0, descentM = 500.0,
            startSocPct = 60.0, nominalBatteryKwh = 69.9, exteriorTempC = 10.0,
        )
        assertTrue("460 km from 60% must recommend a fast-charge stop", longTrip.needsChargeStop)
        assertTrue("Recommended charge minutes must be positive", longTrip.recommendedChargeMin in 8..55)

        val demo = EvRouteEngine.demoRouteMadridValencia(82.0, 69.9)
        val json = EvRouteEngine.toMapJson(demo)
        assertTrue(json.contains("Madrid"))
        assertTrue(json.contains("Valencia"))
        assertTrue(json.contains("IONITY"))
    }

    @Test
    fun pvpcParserAndCheapestChargingWindowWorkAccurately() {
        val sampleRee = """
            {
              "included": [
                {
                  "id": "600",
                  "attributes": { "values": [ { "value": 999.0, "datetime": "2026-11-21T00:00:00.000+01:00" } ] }
                },
                {
                  "id": "1001",
                  "attributes": {
                    "values": [
                      { "value": 150.0, "datetime": "2026-11-21T00:00:00.000+01:00" },
                      { "value": 140.0, "datetime": "2026-11-21T01:00:00.000+01:00" },
                      { "value": 60.0,  "datetime": "2026-11-21T02:00:00.000+01:00" },
                      { "value": 55.0,  "datetime": "2026-11-21T03:00:00.000+01:00" },
                      { "value": 50.0,  "datetime": "2026-11-21T04:00:00.000+01:00" },
                      { "value": 190.0, "datetime": "2026-11-21T05:00:00.000+01:00" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = PvpcEngine.parseReePvpcJson(sampleRee)
        assertEquals(6, parsed.size)
        assertEquals(0.055, parsed[3].eurPerKwh, 0.0001)

        val win = PvpcEngine.findCheapestChargingWindow(
            prices = parsed,
            currentSocPct = 55.0,
            targetSocPct = 80.0,
            nominalBatteryKwh = 69.9,
            wallboxKw = 7.4,
        )
        assertNotNull(win)
        assertEquals("Cheapest 3-hour window must start at 02:00", 2, win!!.startHour)
        assertEquals(3, win.hours)
        assertTrue("Avg price should be ~0.055 €/kWh", win.avgEurPerKwh < 0.06)
    }

    @Test
    fun adBlockerBlocksTrackersAndAllowsStreamingApps() {
        assertTrue(PlusAdBlocker.isBlockedUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(PlusAdBlocker.isBlockedUrl("https://securepubads.g.doubleclick.net/gampad/ads"))
        assertTrue(PlusAdBlocker.isBlockedUrl("https://cdn.taboola.com/libtrc/loader.js"))
        assertFalse(PlusAdBlocker.isBlockedUrl("https://m.youtube.com/watch?v=123"))
        assertFalse(PlusAdBlocker.isBlockedUrl("https://www.netflix.com/browse"))
        assertFalse(PlusAdBlocker.isBlockedUrl("https://abetterrouteplanner.com/"))

        assertEquals("https://lpmff.de", PlusAdBlocker.resolveInputToUrl("lpmff.de"))
        assertTrue(PlusAdBlocker.resolveInputToUrl("cargadores madrid").startsWith("https://www.google.com/search?q="))
    }

    @Test
    fun tvAndRadioAndHomeAssistantParsersWorkCleanly() {
        val tdtJson = """
            {
              "countries": [{
                "name": "Spain",
                "ambits": [{
                  "name": "Generalistas",
                  "channels": [{
                    "name": "La 1 HD",
                    "logo": "https://img/la1.png",
                    "options": [{"format": "m3u8", "url": "https://stream/la1.m3u8"}]
                  }]
                }]
              }]
            }
        """.trimIndent()
        val tdt = PlusTvView.parseTdtChannelsJson(tdtJson)
        assertEquals(1, tdt.size)
        assertEquals("La 1 HD", tdt[0].name)

        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://img/a.png" group-title="Deportes",Teledeporte
            https://stream/tdp.m3u8
        """.trimIndent()
        val parsedM3u = PlusTvView.parseM3uPlaylist(m3u)
        assertEquals(1, parsedM3u.size)
        assertEquals("Deportes", parsedM3u[0].category)

        val rbJson = """
            [
              {"stationuuid":"1","name":"Cadena SER","url_resolved":"https://ser.mp3","countrycode":"ES","tags":"news","bitrate":128},
              {"stationuuid":"2","name":"Cadena SER","url_resolved":"https://ser2.mp3","countrycode":"ES","tags":"news","bitrate":64}
            ]
        """.trimIndent()
        val stations = PlusRadioController.parseRadioBrowserJson(rbJson)
        assertEquals("Duplicate station names must be deduplicated", 1, stations.size)

        val haJson = """
            [
              {"entity_id":"cover.garage","state":"closed","attributes":{"friendly_name":"Garaje"}},
              {"entity_id":"light.salon","state":"on","attributes":{"friendly_name":"Salón"}},
              {"entity_id":"person.carlos","state":"home","attributes":{"friendly_name":"Carlos"}}
            ]
        """.trimIndent()
        val ha = PlusHomeAssistantView.parseStates(haJson)
        assertEquals(2, ha.size)
        assertEquals("cover.garage", ha[0].id)
        assertTrue("Garage cover must require confirmation", ha[0].needsConfirm)
        assertEquals("cover" to "open_cover", PlusHomeAssistantView.serviceFor(ha[0]))
        assertEquals("light" to "toggle", PlusHomeAssistantView.serviceFor(ha[1]))
    }

    @Test
    fun splitScreenLayoutWorksOnC10AndSwapsCleanly() {
        val c10 = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 2560, viewH = 1176, negW = 1920, negH = 1080,
                full = AaMargins(0, 0, 0, 0), dpi = 200, rightHandDrive = false,
            ),
        )
        assertTrue(c10.available)
        val splitNormal = c10.split(swapped = false)
        assertTrue("Split 50/50 must be available on C10 2560x1176", splitNormal.available)
        assertEquals("Normal LHD split puts AA right after compact rail", c10.compactRailPx, splitNormal.aaShiftX)
        assertTrue("Panel must sit on the right half", splitNormal.panelLeftMarginPx > 1000)

        val splitSwapped = c10.split(swapped = true)
        assertTrue(splitSwapped.available)
        assertEquals("Swapped LHD split puts panel right after compact rail", c10.compactRailPx, splitSwapped.panelLeftMarginPx)
        assertTrue("Swapped AA must shift past rail + panel", splitSwapped.aaShiftX > 1000)

        val narrow = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 1280, viewH = 720, negW = 1280, negH = 720,
                full = AaMargins(0, 0, 0, 0), dpi = 160, rightHandDrive = false,
            ),
        )
        assertFalse("Split 50/50 must disable gracefully on narrow 1280px screens", narrow.split(false).available)
    }

    @Test
    fun karaokeLrcParserAndMetadataCleanersWorkCleanly() {
        val sampleLrc = """
            [ti:Die With A Smile]
            [offset:500]
            [00:10.00]I just woke up from a dream
            [00:15.50][01:20.00]If the world was ending
            [00:22.25]I'd wanna be next to you
        """.trimIndent()

        val lines = PlusLyricsEngine.parseLrc(sampleLrc)
        assertEquals("Multi-timestamp lines must expand and sort", 4, lines.size)
        // offset:500 shifts timestamps earlier by 500ms
        assertEquals(9500L, lines[0].ms)
        assertEquals("I just woke up from a dream", lines[0].text)
        assertEquals(15000L, lines[1].ms)
        assertEquals(21750L, lines[2].ms)
        assertEquals(79500L, lines[3].ms)

        assertEquals(-1, PlusLyricsEngine.indexAt(lines, 5000L))
        assertEquals(0, PlusLyricsEngine.indexAt(lines, 10000L))
        assertEquals(1, PlusLyricsEngine.indexAt(lines, 16000L))
        assertEquals(2, PlusLyricsEngine.indexAt(lines, 25000L))
        assertEquals(3, PlusLyricsEngine.indexAt(lines, 90000L))

        assertEquals("Die With A Smile", PlusLyricsEngine.cleanTitle("Die With A Smile (feat. Bruno Mars) - Remastered"))
        assertEquals("Lady Gaga", PlusLyricsEngine.mainArtist("Lady Gaga, Bruno Mars · Audio sin pérdida"))
        assertEquals("Lady Gaga, Bruno Mars", PlusLyricsEngine.stripBadge("Lady Gaga, Bruno Mars · Audio sin pérdida"))

        // The audio buffer is measured live, so the stored fine tuning starts at zero.
        assertEquals(0L, Settings.DEFAULT_KARAOKE_SYNC_OFFSET_MS)

        // Estimated position with -1.5 s compensation and smooth duplicate-second handling
        val tr = PlusNowPlayingBus.Track(
            title = "Die With A Smile",
            artist = "Lady Gaga",
            isPlaying = true,
            positionMs = 15_000L,
            positionUpdatedElapsedMs = 1_000L,
        )
        assertEquals(14_000L, tr.estimatedPositionMs(nowElapsedMs = 1_500L, syncOffsetMs = -1_500L))
        assertEquals(0L, tr.copy(positionMs = 500L).estimatedPositionMs(nowElapsedMs = 1_000L, syncOffsetMs = -1_500L))

        val plainFromSynced = PlusLyricsEngine.unsynced(PlusLyricsEngine.Result(synced = lines))
        assertTrue(plainFromSynced.synced.isEmpty())
        assertTrue(plainFromSynced.plain.contains("I just woke up from a dream"))
    }

    @Test
    fun allPlusIconsAndSafetyLifecycleInvariantsHold() {
        assertTrue(PanelIcons.ALL_IDS.containsAll(listOf("aa", "car", "radio", "tv", "web", "games", "karaoke", "guide", "home", "split", "swap")))
        for (id in PanelIcons.ALL_IDS) {
            val pal = PanelIcons.palette(id, alert = false, darkSurface = true)
            assertEquals(2, pal.size)
        }

        // Verify all WebView / ExoPlayer / Karaoke hosts clean up properly and never touch CarControl or RECORD_AUDIO
        val routeSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/CarRouteTabView.kt").readText()
        assertTrue(routeSrc.contains("w.destroy()"))
        assertFalse(routeSrc.contains("com.leapmotor.carcontrol"))
        assertFalse("CarRouteTabView must never auto-load or fall back to Madrid->Valencia demo", routeSrc.contains("demoRouteMadridValencia"))

        val webSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusWebView.kt").readText()
        assertTrue(webSrc.contains("w.destroy()"))
        assertTrue(webSrc.contains("onPause()"))

        val haSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusHomeAssistantView.kt").readText()
        assertTrue(haSrc.contains("w.destroy()"))

        val tvSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/tv/TvEngine.kt").readText()
        assertTrue(tvSrc.contains("p.release()"))

        val tvLayoutXml = locateAppFile("src/main/res/layout/qu_plus_tv_player.xml").readText()
        assertTrue("TV PlayerView must use texture_view to composite cleanly above Android Auto", tvLayoutXml.contains("texture_view"))

        val karaokeSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusKaraokeView.kt").readText()
        assertTrue(karaokeSrc.contains("fun destroy()"))
        assertFalse(karaokeSrc.contains("RECORD_AUDIO"))
        assertFalse(karaokeSrc.contains("com.leapmotor.carcontrol"))

        val settingsSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusSettingsView.kt").readText()
        assertFalse(settingsSrc.contains("com.leapmotor.carcontrol"))
        assertFalse(settingsSrc.contains("IBinderPool"))

        val radioSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusRadioController.kt").readText()
        assertTrue(radioSrc.contains("p?.release()"))

        assertTrue("Bundled Leaflet JS must exist", locateAppFile("src/main/assets/leaflet/leaflet.js").exists())
        assertTrue("Bundled Leaflet CSS must exist", locateAppFile("src/main/assets/leaflet/leaflet.css").exists())
        assertTrue("Bundled route_map.html must exist", locateAppFile("src/main/assets/route_map.html").exists())
    }

    @Test
    fun wifiDirectChannelMemoryPrioritizesNonDfs5GhzAndFormatsCleanly() {
        assertTrue(AaP2pChannelMemory.isValidNonDfs5Ghz(5180))
        assertTrue(AaP2pChannelMemory.isValidNonDfs5Ghz(5745))
        assertFalse("DFS frequency 5260 MHz must not be chosen explicitly", AaP2pChannelMemory.isValidNonDfs5Ghz(5260))
        assertEquals(36, AaP2pChannelMemory.channelNumberFor(5180))
        assertEquals("5 GHz · ch 36 (5180 MHz)", AaP2pChannelMemory.formatBandAndChannel(5180))

        // Priority: stationAligned > remembered > ch36 default
        assertEquals(5220, AaP2pChannelMemory.chooseFrequencyMhz(5220, 5745, false, 0, 0))
        assertEquals(5745, AaP2pChannelMemory.chooseFrequencyMhz(0, 5745, false, 0, 0))
        assertEquals(5180, AaP2pChannelMemory.chooseFrequencyMhz(0, 0, false, 0, 0))
        // Retry 1 flips band edge (5180 <-> 5745), retry 2 yields to OS band selector (0)
        assertEquals(5745, AaP2pChannelMemory.chooseFrequencyMhz(0, 0, false, 1, 0))
        assertEquals(5180, AaP2pChannelMemory.chooseFrequencyMhz(0, 5745, false, 1, 0))
        assertEquals(0, AaP2pChannelMemory.chooseFrequencyMhz(0, 0, false, 2, 0))
        assertEquals(0, AaP2pChannelMemory.chooseFrequencyMhz(5180, 5745, true, 0, 0))
    }

    @Test
    fun dayNightThemeAndWeatherBusSwitchCleanly() {
        try {
            assertTrue(PanelTheme.apply(isNight = false))
            assertFalse(PanelFormat.isNight)
            assertEquals(0xFFEDF2F7.toInt(), PanelFormat.BG)
            assertEquals(0xFF0F1A24.toInt(), PanelFormat.TEXT)
            assertTrue(PanelTheme.resolveIsNight(PanelTheme.MODE_DARK, systemNight = false, hourOfDay = 12))
            assertFalse(PanelTheme.resolveIsNight(PanelTheme.MODE_LIGHT, systemNight = true, hourOfDay = 23))
            assertFalse(PanelTheme.resolveIsNight(PanelTheme.MODE_AUTO, systemNight = null, hourOfDay = 14))
            assertTrue(PanelTheme.resolveIsNight(PanelTheme.MODE_AUTO, systemNight = null, hourOfDay = 22))
        } finally {
            PanelTheme.apply(isNight = true)
        }
        assertTrue(PanelFormat.isNight)

        PlusWeatherBus.publish(14.5, "⛅")
        assertEquals(14.5, PlusWeatherBus.latestTempC, 0.01)
        PlusWeatherBus.publish(Double.NaN, "")
        assertEquals("NaN publish must not overwrite valid temperature", 14.5, PlusWeatherBus.latestTempC, 0.01)
        PlusWeatherBus.publish(-0.04, "☁️", 48.2082, 16.3738)
        assertEquals("Negative near-zero temp should normalize to +0.0", 0.0, PlusWeatherBus.latestTempC, 0.0001)
        assertFalse(PlusWeatherBus.isValidCoord(0.0, 0.0))
        assertFalse(PlusWeatherBus.isValidCoord(32.0864169, 118.796877))
        assertTrue(PlusWeatherBus.isValidCoord(48.2082, 16.3738))

        val baseWeather = PlusWeatherBus.LocalWeather(
            tempC = -1.0,
            emoji = "☁️",
            updatedElapsedMs = 1_000L,
            sourceLat = 48.05,
            sourceLon = 16.25,
        )
        assertTrue(
            "Cache within 5 min and < 0.03 deg should stay fresh",
            PlusWeatherBus.isCacheFresh(baseWeather, 48.06, 16.26, 1_000L + 4 * 60_000L),
        )
        assertFalse(
            "Cache at or past 5 min must expire",
            PlusWeatherBus.isCacheFresh(baseWeather, 48.05, 16.25, 1_000L + 5 * 60_000L),
        )
        assertFalse(
            "Cache moving >= 0.03 deg (~3 km) must expire",
            PlusWeatherBus.isCacheFresh(baseWeather, 48.09, 16.25, 1_000L + 60_000L),
        )

        val vhalPreferred = SafeLeapBatteryProbe.VehicleSnapshot(
            vhal = SafeVhalReadOnlyProbe.VhalSnapshot(outsideTempC = -3.0),
        )
        assertEquals(
            "VHAL outsideTempC must win over PlusWeatherBus when AutoSDK tx 43 is unset",
            -3.0,
            vhalPreferred.effectiveExteriorTempC,
            0.001,
        )
    }

    @Test
    fun chargeLogEngineSerializesSessionsAndProvidesC10Curve() {
        val demo = ChargeLogEngine.demoState(1_700_000_000_000L)
        assertEquals(3, demo.history.size)
        assertTrue(demo.history[0].isDc)
        assertEquals("Default DEMO charge curve must be ProMax 800V (180 kW)", 180.0, demo.history[0].peakKw, 0.1)
        assertEquals(52.4, demo.history[0].addedKwh, 0.1)
        assertTrue(ChargeLogEngine.C10_REF_DC_CURVE.size >= 8)
        assertTrue(ChargeLogEngine.C10_800V_REF_DC_CURVE.size >= 8)

        val demoPro = ChargeLogEngine.demoState(1_700_000_000_000L, ChargeLogEngine.PROFILE_C10_PRO)
        assertEquals(84.0, demoPro.history[0].peakKw, 0.1)

        val demoReev = ChargeLogEngine.demoState(1_700_000_000_000L, ChargeLogEngine.PROFILE_C10_REEV)
        assertEquals(64.0, demoReev.history[0].peakKw, 0.1)

        val json = ChargeLogEngine.toJson(demo.history[0])
        val restored = ChargeLogEngine.fromJson(json)
        assertNotNull(restored)
        assertEquals(demo.history[0].addedKwh, restored!!.addedKwh, 0.01)
        assertEquals(demo.history[0].curve.size, restored.curve.size)
    }

    @Test
    fun dgtTrafficAndEpgXmlParsersWorkCleanly() {
        val dgtXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <d2:payload xmlns:d2="http://datex2.eu/schema/3/d2Payload" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
              <sit:situation id="DGT-1">
                <sit:situationRecord xsi:type="sit:Accident">
                  <sit:cause><sit:causeType>accident</sit:causeType></sit:cause>
                  <loc:roadName>A-3</loc:roadName>
                  <loc:kilometrePoint>24.5</loc:kilometrePoint>
                  <loc:latitude>40.320</loc:latitude>
                  <loc:longitude>-3.510</loc:longitude>
                </sit:situationRecord>
              </sit:situation>
              <sit:situation id="DGT-2">
                <sit:situationRecord xsi:type="sit:MaintenanceWorks">
                  <sit:roadMaintenanceType>roadworks</sit:roadMaintenanceType>
                  <loc:roadName>M-30</loc:roadName>
                  <loc:latitude>40.420</loc:latitude>
                  <loc:longitude>-3.690</loc:longitude>
                </sit:situationRecord>
              </sit:situation>
            </d2:payload>
        """.trimIndent()
        val incidents = PlusDgtTrafficEngine.parseDatex2(dgtXml.byteInputStream())
        assertEquals(2, incidents.size)
        assertEquals(PlusDgtTrafficEngine.Kind.ACCIDENT, incidents[0].kind)
        assertEquals("A-3", incidents[0].road)
        assertEquals(PlusDgtTrafficEngine.Kind.ROADWORKS, incidents[1].kind)

        val nearby = PlusDgtTrafficEngine.nearby(incidents, 40.4168, -3.7038, radiusKm = 40.0)
        assertEquals(2, nearby.size)
        assertEquals("Serious accident must rank first", "DGT-1", nearby[0].incident.id)

        val onRoute = PlusDgtTrafficEngine.alongRoute(incidents, listOf(40.41 to -3.70, 40.32 to -3.51), corridorKm = 2.0)
        assertEquals(2, onRoute.size)

        // XMLTV EPG parser
        assertEquals("la1", PlusEpgEngine.normalizeName("La 1 HD"))
        assertEquals("la1", PlusEpgEngine.normalizeName("La1.TV"))
        val tStart = PlusEpgEngine.parseXmlTvTime("20261121150000 +0100")
        val tStop = PlusEpgEngine.parseXmlTvTime("20261121160000 +0100")
        assertTrue(tStop - tStart == 3_600_000L)

        val epgXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="La1.TV"><display-name>La 1</display-name></channel>
              <programme start="20261121150000 +0100" stop="20261121160000 +0100" channel="La1.TV">
                <title>Telediario 1</title>
              </programme>
              <programme start="20261121160000 +0100" stop="20261121170000 +0100" channel="La1.TV">
                <title>El Tiempo</title>
              </programme>
            </tv>
        """.trimIndent()
        val guide = PlusEpgEngine.parse(epgXml.byteInputStream(), nowMs = tStart + 600_000L)
        assertEquals("Telediario 1", guide.now("LA 1 HD", tStart + 600_000L)?.title)
        assertEquals("El Tiempo", guide.next("La 1", tStart + 600_000L)?.title)
    }

    @Test
    fun activeEvRouteBusComputesNextStopArrivalSocAndTransitionsPastStop() {
        val stop = EvRouteEngine.ChargerStop(
            name = "IONITY Aranjuez",
            operator = "IONITY",
            lat = 40.03,
            lon = -3.60,
            powerKw = 350.0,
            distanceAlongKm = 180.0,
        )
        val plan = EvRouteEngine.RoutePlan(
            originName = "Origen",
            destName = "Sevilla",
            distanceKm = 520.0,
            durationMin = 300.0,
            points = listOf(
                EvRouteEngine.GeoPoint(40.42, -3.70, "Origen"),
                EvRouteEngine.GeoPoint(40.03, -3.60),
                EvRouteEngine.GeoPoint(38.98, -3.92),
                EvRouteEngine.GeoPoint(37.88, -4.77),
                EvRouteEngine.GeoPoint(37.39, -5.98, "Sevilla"),
            ),
            elevationsM = listOf(650.0, 500.0, 620.0, 120.0, 12.0),
            climbM = 600.0,
            descentM = 1200.0,
            startSocPct = 70.0,
            arrivalSocPct = -10.0,
            estimatedKwh = 85.0,
            avgKwhPer100 = 18.5,
            nominalKwh = 69.9,
            recommendedStop = stop,
            chargeMinutesEst = 24,
            chargers = listOf(stop),
            weather = null,
        )

        // Al principio de la ruta: debe apuntar a la parada de carga con un % SoC de llegada > 10%
        val pStart = ActiveEvRouteBus.computeLiveProgress(plan = plan, currentSocPct = 70.0)
        assertTrue("Before charger, next stop must be the charging stop", pStart.nextStopIsCharger)
        assertEquals("IONITY Aranjuez", pStart.nextStopName)
        assertEquals(180.0, pStart.distanceToNextStopKm, 1.0)
        assertTrue("Arrival SoC at 180 km charger from 70% must be realistic (15..45%)", pStart.arrivalSocAtNextStopPct in 15.0..45.0)

        // Si ya pasamos la parada (punto índice 3 = 75% del trayecto = 390 km) con 68% tras recargar:
        val pAfter = ActiveEvRouteBus.computeLiveProgress(
            plan = plan,
            currentLat = 37.88,
            currentLon = -4.77,
            currentSocPct = 68.0,
        )
        assertFalse("Once past charger, next stop must become final destination", pAfter.nextStopIsCharger)
        assertEquals("Sevilla", pAfter.nextStopName)
        assertEquals(130.0, pAfter.distanceToNextStopKm, 2.0)
        assertTrue("Arrival SoC for final 130 km from 68% must be > 25%", pAfter.arrivalSocAtNextStopPct > 25.0)
    }

    @Test
    fun chargeProfilesCoverAllFourOfficialC10VariantsAndBatteryTempBands() {
        val fallback = ChargeLogEngine.detectProfile(nominalBatteryKwh = Double.NaN, isReev = false)
        assertEquals("Missing AutoSDK must default to ProMax 800V", ChargeLogEngine.PROFILE_C10_PROMAX, fallback)

        val pro = ChargeLogEngine.detectProfile(nominalBatteryKwh = 69.9, isReev = false)
        assertEquals(84.0, pro.peakKw, 0.1)
        assertEquals(215, pro.horsePowerCv)
        assertEquals(158.0, pro.motorPowerKw, 0.1)
        assertEquals(400, pro.voltageV)
        assertEquals(100.0, pro.yAxisMaxKw, 0.1)

        val proMax = ChargeLogEngine.detectProfile(nominalBatteryKwh = 81.9, isReev = false)
        assertEquals(180.0, proMax.peakKw, 0.1)
        assertEquals(299, proMax.horsePowerCv)
        assertEquals(220.0, proMax.motorPowerKw, 0.1)
        assertEquals(200.0, proMax.yAxisMaxKw, 0.1)
        assertTrue(proMax.label.contains("800V"))

        val awd = ChargeLogEngine.resolveProfile("promax_awd", nominalBatteryKwh = 81.9, isReev = false)
        assertEquals(180.0, awd.peakKw, 0.1)
        assertEquals(598, awd.horsePowerCv)
        assertEquals(440.0, awd.motorPowerKw, 0.1)
        assertEquals(20.9, awd.wltpKwhPer100, 0.01)

        val reev = ChargeLogEngine.detectProfile(nominalBatteryKwh = 28.4, isReev = true)
        assertEquals(64.0, reev.peakKw, 0.1)
        assertEquals(215, reev.horsePowerCv)
        assertEquals(80.0, reev.yAxisMaxKw, 0.1)

        assertEquals(pro, ChargeLogEngine.resolveProfile("pro", 81.9, false))
        assertEquals(proMax, ChargeLogEngine.resolveProfile("auto", 81.9, false))
        assertEquals(reev, ChargeLogEngine.resolveProfile("reev", 81.9, false))

        // HV battery temp resolution + band classification
        assertEquals(26.0, ChargeLogEngine.resolveBatteryTempC(SafeLeapBatteryProbe.demoSnapshot()), 0.1)
        assertTrue(ChargeLogEngine.resolveBatteryTempC(SafeLeapBatteryProbe.VehicleSnapshot()).isNaN())
        assertEquals(ChargeLogEngine.BatteryTempBand.UNKNOWN, ChargeLogEngine.classifyBatteryTemp(Double.NaN))
        assertEquals(ChargeLogEngine.BatteryTempBand.COLD, ChargeLogEngine.classifyBatteryTemp(6.0))
        assertEquals(ChargeLogEngine.BatteryTempBand.COOL, ChargeLogEngine.classifyBatteryTemp(15.0))
        assertEquals(ChargeLogEngine.BatteryTempBand.OPTIMAL, ChargeLogEngine.classifyBatteryTemp(26.0))
        assertEquals(ChargeLogEngine.BatteryTempBand.HOT, ChargeLogEngine.classifyBatteryTemp(44.0))

        // 800V 81.9 kWh charges faster per stop than 400V 69.9 kWh, and AWD consumes more than RWD ProMax
        val est800 = EvRouteEngine.estimateEvEnergy(
            distanceKm = 520.0, durationMin = 290.0, climbM = 500.0, descentM = 400.0,
            startSocPct = 60.0, nominalBatteryKwh = 81.9, exteriorTempC = 15.0, profile = proMax,
        )
        val estAwd = EvRouteEngine.estimateEvEnergy(
            distanceKm = 520.0, durationMin = 290.0, climbM = 500.0, descentM = 400.0,
            startSocPct = 60.0, nominalBatteryKwh = 81.9, exteriorTempC = 15.0, profile = awd,
        )
        val est400 = EvRouteEngine.estimateEvEnergy(
            distanceKm = 520.0, durationMin = 290.0, climbM = 500.0, descentM = 400.0,
            startSocPct = 60.0, nominalBatteryKwh = 69.9, exteriorTempC = 15.0, profile = pro,
        )
        assertTrue("800V stop must take fewer minutes than 400V stop", est800.recommendedChargeMin < est400.recommendedChargeMin)
        assertTrue("ProMax AWD must estimate higher total kWh than ProMax RWD", estAwd.totalKwh > est800.totalKwh + 5.0)
    }

    @Test
    fun chargeProfilesIncludeOfficialB03xB05AndB10Specs() {
        val b03xPro = ChargeLogEngine.detectProfile(nominalBatteryKwh = 39.8, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B03X_PRO, b03xPro)
        assertFalse(b03xPro.isReev)
        assertEquals(176, b03xPro.horsePowerCv)
        assertEquals(130.0, b03xPro.motorPowerKw, 0.1)
        assertEquals(200, b03xPro.torqueNm)
        assertEquals("FWD", b03xPro.drivetrain)
        assertEquals(100.0, b03xPro.peakKw, 0.1)
        assertEquals(292, b03xPro.wltpRangeKm)
        assertEquals(1920.0, b03xPro.massKg, 0.1)

        val b03xProMax = ChargeLogEngine.detectProfile(nominalBatteryKwh = 53.0, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B03X_PROMAX, b03xProMax)
        assertEquals(197, b03xProMax.horsePowerCv)
        assertEquals(145.0, b03xProMax.motorPowerKw, 0.1)
        assertEquals(133.0, b03xProMax.peakKw, 0.1)
        assertEquals(382, b03xProMax.wltpRangeKm)

        val b05Pro = ChargeLogEngine.detectProfile(nominalBatteryKwh = 56.2, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B05_PRO, b05Pro)
        assertEquals("RWD", b05Pro.drivetrain)
        assertEquals(218, b05Pro.horsePowerCv)
        assertEquals(160.0, b05Pro.motorPowerKw, 0.1)
        assertEquals(240, b05Pro.torqueNm)
        assertEquals(140.0, b05Pro.peakKw, 0.1)
        assertEquals(401, b05Pro.wltpRangeKm)
        assertEquals(1749.0, b05Pro.massKg, 0.1)

        val b05ProMax = ChargeLogEngine.detectProfile(nominalBatteryKwh = 67.1, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B05_PROMAX, b05ProMax)
        assertEquals(168.0, b05ProMax.peakKw, 0.1)
        assertEquals(482, b05ProMax.wltpRangeKm)
        assertEquals(6.64, b05ProMax.zeroTo100Sec, 0.01)

        val b10Pro = ChargeLogEngine.detectProfile(nominalBatteryKwh = 60.8, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B10_PRO, b10Pro)
        assertEquals(400, b10Pro.wltpRangeKm)
        assertEquals(25, b10Pro.charge10to80Min)
        assertEquals(1780.0, b10Pro.massKg, 0.1)

        val b10ProMax = ChargeLogEngine.detectProfile(nominalBatteryKwh = 68.7, isReev = false)
        assertEquals(ChargeLogEngine.PROFILE_B10_PROMAX, b10ProMax)
        assertEquals(434, b10ProMax.wltpRangeKm)
        assertEquals(168.0, b10ProMax.peakKw, 0.1)
        assertEquals(25, b10ProMax.charge10to80Min)

        assertEquals(b03xPro, ChargeLogEngine.resolveProfile("b03x_pro", 81.9, false))
        assertEquals(b03xProMax, ChargeLogEngine.resolveProfile("b03x_promax", 81.9, false))
        assertEquals(b05Pro, ChargeLogEngine.resolveProfile("b05_pro", 81.9, false))
        assertEquals(b05ProMax, ChargeLogEngine.resolveProfile("b05_promax", 81.9, false))
        assertEquals(b10Pro, ChargeLogEngine.resolveProfile("b10_pro", 81.9, false))
        assertEquals(b10ProMax, ChargeLogEngine.resolveProfile("b10_promax", 81.9, false))
        // #206: the European B10 with the 56.2 kWh pack, chosen by hand.
        val b10Life = ChargeLogEngine.resolveProfile("b10_life", 81.9, false)
        assertEquals(ChargeLogEngine.PROFILE_B10_LIFE, b10Life)
        assertEquals(56.2, b10Life.nominalKwh, 0.01)
        assertEquals(361, b10Life.wltpRangeKm)
        assertEquals("B10", b10Life.modelFamily)
        assertTrue(ChargeLogEngine.ALL_PROFILES.contains(b10Life))

        val estB05 = EvRouteEngine.estimateEvEnergy(
            distanceKm = 300.0, durationMin = 180.0, climbM = 400.0, descentM = 300.0,
            startSocPct = 90.0, nominalBatteryKwh = 67.1, exteriorTempC = 19.0, profile = b05ProMax,
        )
        assertTrue("B05 ProMax must estimate positive consumption", estB05.totalKwh > 30.0)
        assertTrue("B05 ProMax with 90% SoC on 300 km must have positive arrival SoC", estB05.arrivalSocPct > 10.0)
    }

    @Test
    fun usbOnlyLogExportAndUiFixesHold() {
        val settingsFrag = locateAppFile("src/main/java/com/andrerinas/openheadunit/main/QonectaSettingsFragment.kt").readText()
        assertTrue("QonectaSettingsFragment must use CarFiles.createDocumentIntent", settingsFrag.contains("CarFiles.createDocumentIntent"))
        assertFalse("QonectaSettingsFragment must never auto-save logs to internal Downloads", settingsFrag.contains("saveToDownloads"))

        val diagFrag = locateAppFile("src/main/java/com/andrerinas/openheadunit/main/DiagnosticsFragment.kt").readText()
        assertTrue("DiagnosticsFragment must use CarFiles.createDocumentIntent", diagFrag.contains("CarFiles.createDocumentIntent"))
        assertFalse("DiagnosticsFragment must never auto-save logs to internal Downloads", diagFrag.contains("saveToDownloads"))

        val carPlayAct = locateAppFile("src/main/java/com/shilapi/xcertplay/LeapCarPlayActivity.kt").readText()
        assertTrue("LeapCarPlayActivity must use CarFiles.createDocumentIntent", carPlayAct.contains("CarFiles.createDocumentIntent"))
        assertFalse("LeapCarPlayActivity must never auto-save logs to internal Downloads", carPlayAct.contains("saveToDownloads"))

        val plusSettings = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusSettingsView.kt").readText()
        assertFalse("PlusSettingsView must not auto-save logs to internal Downloads", plusSettings.contains("saveToDownloads"))

        val statusView = locateAppFile("src/main/java/com/headqlink/unit/extended/CarStatusView.kt").readText()
        assertFalse("CarStatusView must not gate 3D WebView on EU C10 tx45 screenOn stub", statusView.contains("setScreenAwake"))

        val tripsView = locateAppFile("src/main/java/com/headqlink/unit/extended/CarTripsTabView.kt").readText()
        assertFalse("CarTripsTabView must not use LeapOS white AlertDialog.Builder", tripsView.contains("AlertDialog.Builder"))
        assertTrue("CarTripsTabView must render dark Leaflet route map", tripsView.contains("route_map.html"))
    }

    @Test
    fun v067UiAndReconnectPolicies() {
        // 1. BatteryLevelBarView fill fraction clamping
        assertEquals(0f, BatteryLevelBarView.fillFraction(0.0), 0.0001f)
        assertEquals(0.49f, BatteryLevelBarView.fillFraction(49.0), 0.0001f)
        assertEquals(1f, BatteryLevelBarView.fillFraction(100.0), 0.0001f)
        assertEquals(0f, BatteryLevelBarView.fillFraction(-12.0), 0.0001f)
        assertEquals(1f, BatteryLevelBarView.fillFraction(130.0), 0.0001f)

        // 2. ActiveRouteOverlayView clampOverlayPosition bounds
        assertEquals(
            200 to 50,
            ActiveRouteOverlayView.clampOverlayPosition(200, 50, overlayW = 300, overlayH = 60, minX = 12, maxX = 1200, minY = 12, maxY = 1000),
        )
        assertEquals(
            12 to 12,
            ActiveRouteOverlayView.clampOverlayPosition(-40, -10, overlayW = 300, overlayH = 60, minX = 12, maxX = 1200, minY = 12, maxY = 1000),
        )
        assertEquals(
            900 to 940,
            ActiveRouteOverlayView.clampOverlayPosition(1100, 990, overlayW = 300, overlayH = 60, minX = 12, maxX = 1200, minY = 12, maxY = 1000),
        )
        assertEquals(
            12 to 12,
            ActiveRouteOverlayView.clampOverlayPosition(100, 100, overlayW = 2000, overlayH = 1500, minX = 12, maxX = 1200, minY = 12, maxY = 1000),
        )

        // 3. PlusTvView ViewMode options
        assertEquals(listOf("NORMAL", "LARGE", "TRUE_FULLSCREEN"), PlusTvView.ViewMode.entries.map { it.name })

        // 4. Direct cloud snapshot publication & cleanup
        CompanionBridgeHost.clearDirectCloudEnrich()
        assertNull(CompanionBridgeHost.cloudEnrich.value)
        CompanionBridgeHost.publishDirectCloudEnrich(
            CompanionBridgeHost.CloudEnrichSnapshot(
                odometerKm = 12345.0,
                batTempMinC = 22.0,
                receivedAtMs = 1_000L,
            ),
        )
        val published = CompanionBridgeHost.cloudEnrich.value
        assertNotNull(published)
        assertEquals(CompanionBridgeHost.SOURCE_UNIT_CLOUD, published?.source)
        assertEquals(22.0, published?.batTempMinC ?: Double.NaN, 0.01)
        CompanionBridgeHost.clearDirectCloudEnrich()
        assertNull(CompanionBridgeHost.cloudEnrich.value)

        // 5. Fast Wi-Fi Direct arrival wake policy
        assertTrue(
            NativeHandoffPolicy.shouldTriggerArrivalWake(
                isRunning = true,
                listenersClosed = false,
                attemptInFlight = false,
                sessionUp = false,
                elapsedSinceLastWakeMs = NativeHandoffPolicy.ARRIVAL_WAKE_DEBOUNCE_MS,
            ),
        )
        assertFalse(
            NativeHandoffPolicy.shouldTriggerArrivalWake(
                isRunning = true,
                listenersClosed = false,
                attemptInFlight = false,
                sessionUp = false,
                elapsedSinceLastWakeMs = NativeHandoffPolicy.ARRIVAL_WAKE_DEBOUNCE_MS - 1L,
            ),
        )
        assertFalse(
            NativeHandoffPolicy.shouldTriggerArrivalWake(
                isRunning = true,
                listenersClosed = false,
                attemptInFlight = true,
                sessionUp = false,
                elapsedSinceLastWakeMs = 60_000L,
            ),
        )
        assertFalse(
            NativeHandoffPolicy.shouldTriggerArrivalWake(
                isRunning = true,
                listenersClosed = true,
                attemptInFlight = false,
                sessionUp = false,
                elapsedSinceLastWakeMs = 60_000L,
            ),
        )
        assertFalse(
            NativeHandoffPolicy.shouldTriggerArrivalWake(
                isRunning = true,
                listenersClosed = false,
                attemptInFlight = false,
                sessionUp = true,
                elapsedSinceLastWakeMs = 60_000L,
            ),
        )

        // 6. Battery temp deduplication + strictly read-only cloud verification
        val statusView = locateAppFile("src/main/java/com/headqlink/unit/extended/CarStatusView.kt").readText()
        assertFalse("CarStatusView must not repeat Bat temp in carDriveModeView/silhouetteNoteView", statusView.contains("Bat \${PanelFormat.number(cloud.batTempMinC"))

        val driveTab = locateAppFile("src/main/java/com/headqlink/unit/extended/CarInstrumentsTabView.kt").readText()
        assertFalse("Drive tab must not repeat battery temperature (it lives in Status)", driveTab.contains("Temp. batería"))

        val leapApiSrc = locateAppFile("src/main/java/com/headqlink/unit/cloud/LeapApi.java").readText()
        assertFalse("Unit+ LeapApi must remain strictly read-only (no remote/ctl)", leapApiSrc.contains("remote/ctl"))
        assertFalse("Unit+ LeapApi must remain strictly read-only (no operPwd)", leapApiSrc.contains("operPwd"))

        // 7. Favorite startup screen resolution & safe M3U streaming guards
        assertEquals("aa", Settings.resolveInitialHomeProtocol("last", "aa"))
        assertEquals("carplay", Settings.resolveInitialHomeProtocol("last", "carplay"))
        assertEquals("carplay", Settings.resolveInitialHomeProtocol("carplay", "aa"))
        assertEquals("aa", Settings.resolveInitialHomeProtocol("aa", "carplay"))
        assertEquals("carplay", Settings.resolveInitialHomeProtocol("car", "carplay"))

        val hugeM3u = buildString {
            append("#EXTM3U\n")
            repeat(50) { i ->
                append("#EXTINF:-1 tvg-logo=\"https://img/$i.png\" group-title=\"Cat$i\",Canal $i\n")
                append("https://stream/$i.m3u8\n")
            }
        }
        val capped = PlusTvView.parseM3uPlaylist(hugeM3u, maxChannels = 5)
        assertEquals(5, capped.size)
        assertEquals("Canal 0", capped[0].name)
        assertEquals("https://img/0.png", capped[0].logo)
        assertEquals("Cat0", capped[0].category)

        val httpBridgeSrc = locateAppFile("src/main/java/com/headqlink/unit/bridgehost/UnitHttpBridge.kt").readText()
        assertTrue("UnitHttpBridge must cap download bytes", httpBridgeSrc.contains("MAX_BODY_BYTES"))
        assertTrue("UnitHttpBridge must catch Throwable to avoid OOM crash", httpBridgeSrc.contains("catch (_: Throwable)"))
    }

    @Test
    fun evRouteSimulateBatteryCurveIsConsistentAcrossStopsAndDrivingProgress() {
        val c1 = EvRouteEngine.ChargerStop("IONITY 180", "IONITY", 40.0, -3.5, 350.0, distanceAlongKm = 180.0)
        val c2 = EvRouteEngine.ChargerStop("Zunder 180", "Zunder", 39.0, -3.9, 180.0, distanceAlongKm = 320.0)
        val basePlan = EvRouteEngine.RoutePlan(
            originName = "Madrid",
            destName = "Málaga",
            distanceKm = 520.0,
            durationMin = 300.0,
            points = listOf(
                EvRouteEngine.GeoPoint(40.41, -3.70, "Madrid"),
                EvRouteEngine.GeoPoint(40.00, -3.50),
                EvRouteEngine.GeoPoint(39.00, -3.90),
                EvRouteEngine.GeoPoint(36.72, -4.42, "Málaga"),
            ),
            elevationsM = listOf(650.0, 580.0, 610.0, 15.0),
            climbM = 500.0,
            descentM = 1100.0,
            startSocPct = 70.0,
            arrivalSocPct = -25.0,
            estimatedKwh = 77.8,
            avgKwhPer100 = 15.0,
            nominalKwh = 81.9,
            recommendedStop = c1,
            chargeMinutesEst = 20,
            chargers = listOf(c1, c2),
            weather = null,
            selectedStops = listOf(c1),
        )

        val withStop = EvRouteEngine.recomputeWithSelectedStops(basePlan, listOf(c1))
        val sim = EvRouteEngine.simulateBatteryCurve(withStop, currentSocPct = 70.0, drivenKm = 0.0)
        assertEquals(1, sim.stopLegs.size)
        assertTrue("With stop selected, destination arrival SoC must be >= 15%", sim.finalArrivalSocPct >= 15.0)
        assertEquals(sim.finalArrivalSocPct, withStop.finalArrivalSocWithStopsPct, 0.05)

        // Adding 2nd stop increases total stops and preserves chronological order
        val twoStops = EvRouteEngine.recomputeWithSelectedStops(basePlan, listOf(c2, c1))
        assertEquals(listOf("IONITY 180", "Zunder 180"), twoStops.selectedStops.map { it.name })
        val sim2 = EvRouteEngine.simulateBatteryCurve(twoStops, currentSocPct = 70.0, drivenKm = 0.0)
        assertEquals(2, sim2.stopLegs.size)

        // While driving past 210 km with 72%, simulation only shows remaining stop (Zunder 180)
        val simDriving = EvRouteEngine.simulateBatteryCurve(twoStops, currentSocPct = 72.0, drivenKm = 210.0)
        assertEquals(1, simDriving.stopLegs.size)
        assertEquals("Zunder 180", simDriving.stopLegs.first().charger.name)
    }

    @Test
    fun evRoutePlanAutoStopsMultiStopAndOverpassParser() {
        val pts = List(12) { idx ->
            EvRouteEngine.GeoPoint(40.4 + idx * 0.08, -3.7 + idx * 0.55)
        }
        val elevs = List(12) { 500.0 + (it % 4) * 120.0 }
        // 603 km at 73% SoC using 138% SoC (~113 kWh): must plan >= 2 stops even if Overpass returns empty!
        val (offlineStops, usedFallbackOffline) = EvRouteEngine.planAutoStops(
            points = pts,
            elevationsM = elevs,
            distanceKm = 603.0,
            startSocPct = 73.0,
            usedPctTotal = 138.0,
            chargers = emptyList(),
        )
        assertFalse(usedFallbackOffline)
        assertTrue("603 km route at 73% SoC must plan at least 2 stops, got ${offlineStops.size}", offlineStops.size >= 2)
        val offlinePlan = EvRouteEngine.recomputeWithSelectedStops(
            EvRouteEngine.RoutePlan(
                originName = "Origen",
                destName = "Barcelona",
                distanceKm = 603.0,
                durationMin = 400.0,
                points = pts,
                elevationsM = elevs,
                climbM = 1700.0,
                descentM = 2300.0,
                startSocPct = 73.0,
                arrivalSocPct = -65.0,
                estimatedKwh = 113.0,
                avgKwhPer100 = 18.7,
                nominalKwh = 81.9,
                recommendedStop = offlineStops.first(),
                chargeMinutesEst = 25,
                chargers = emptyList(),
                weather = null,
                selectedStops = offlineStops,
            ),
            offlineStops,
        )
        assertTrue(
            "Final arrival SoC with auto stops must be >= 14%, was ${offlinePlan.finalArrivalSocWithStopsPct}",
            offlinePlan.finalArrivalSocWithStopsPct >= 14.0,
        )

        // Overpass parser: supports node + way(center), filters far-off (>18 km), and infers HPC kW
        val overpassJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "lat": ${pts[3].lat},
                  "lon": ${pts[3].lon},
                  "tags": {
                    "amenity": "charging_station",
                    "name": "IONITY Ariza",
                    "operator": "IONITY",
                    "socket:type2_combo": "4"
                  }
                },
                {
                  "type": "way",
                  "center": { "lat": ${pts[7].lat}, "lon": ${pts[7].lon} },
                  "tags": {
                    "amenity": "charging_station",
                    "name": "Zunder Lleida",
                    "operator": "Zunder",
                    "socket:type2_combo:output": "180 kW"
                  }
                },
                {
                  "type": "node",
                  "lat": ${pts[5].lat + 1.2},
                  "lon": ${pts[5].lon + 1.2},
                  "tags": {
                    "amenity": "charging_station",
                    "name": "Demasiado Lejos",
                    "operator": "Other"
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = EvRouteEngine.parseOverpassChargers(overpassJson, pts, distanceKm = 603.0)
        assertEquals(2, parsed.size)
        assertEquals("IONITY Ariza", parsed[0].name)
        assertEquals(350.0, parsed[0].powerKw, 0.1)
        assertEquals("Zunder Lleida", parsed[1].name)
        assertEquals(180.0, parsed[1].powerKw, 0.1)

        // With real chargers present across legs, rerankPlan selects multi-stop real chargers
        val realPlan = offlinePlan.copy(chargers = parsed)
        val reranked = EvRouteEngine.rerankPlan(realPlan, com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY)
        assertTrue(reranked.selectedStops.size >= 2)
        assertTrue(reranked.finalArrivalSocWithStopsPct >= 14.0)
    }

    @Test
    fun carPlayCleanModeAndDemoDefaultInvariantsHold() {
        assertEquals("carplay", Settings.resolveInitialHomeProtocol("carplay", "aa"))
        assertEquals("aa", Settings.resolveInitialHomeProtocol("aa", "carplay"))
        assertEquals("carplay", Settings.resolveInitialHomeProtocol("last", "carplay"))
        assertEquals("aa", Settings.resolveInitialHomeProtocol("last", "aa"))

        val settingsSrc = locateAppFile("src/main/java/com/andrerinas/openheadunit/utils/Settings.kt").readText()
        assertTrue(
            "Modo DEMO must default to false in Settings.kt",
            settingsSrc.contains("prefs.getBoolean(KEY_PANEL_DEMO, false)"),
        )
        assertTrue(
            "Settings.isCarPlayMode helper must exist",
            settingsSrc.contains("val isCarPlayMode: Boolean"),
        )

        val homeSrc = locateAppFile("src/main/java/com/andrerinas/openheadunit/main/HomeFragment.kt").readText()
        assertTrue(homeSrc.contains("visibility = if (activeProtocol == Protocol.CARPLAY) View.GONE else View.VISIBLE"))

        val plusSettingsSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusSettingsView.kt").readText()
        assertTrue(plusSettingsSrc.contains("if (!settings.isCarPlayMode)"))

        val qonectaSettingsSrc = locateAppFile("src/main/java/com/andrerinas/openheadunit/main/QonectaSettingsFragment.kt").readText()
        assertTrue(qonectaSettingsSrc.contains("if (!settings.isCarPlayMode)"))

        val routeSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/CarRouteTabView.kt").readText()
        assertTrue(routeSrc.contains("navAppBar.visibility = if (carPlay) View.GONE else View.VISIBLE"))
        assertTrue(routeSrc.contains("goMapsPill.visibility = if (carPlay) View.GONE else View.VISIBLE"))
    }

    @Test
    fun gMeterKinematicEstimatorSmoothsAndUsesNmeaCourseFallback() {
        val rmcFix = SafeLeapBatteryProbe.parseNmeaSentence(
            "\$GPRMC,123519,A,4025.000,N,00342.000,W,024.5,084.4,230394,,,A*48",
        )
        assertNotNull(rmcFix)
        assertEquals(84.4, rmcFix!!.bearingDeg, 0.01)

        // Mild acceleration must stay well below 1.20g without overshooting
        val (latAcc, longAcc) = CarInstrumentsTabView.estimateKinematicG(
            prevSpeedKmh = 30.0,
            speedKmh = 33.0,
            dtSec = 0.5,
            steeringAngleDeg = Double.NaN,
            prevBearingDeg = 90.0,
            bearingDeg = 90.0,
            prevLongG = 0f,
            prevLatG = 0f,
        )
        assertTrue("Mild accel longG=$longAcc should stay positive and realistic", longAcc in 0.02f..0.35f)
        assertEquals(0f, latAcc, 0.001f)

        // Unphysical speed quantization spike (> 22 km/h in < 1s) is rejected
        val (_, spikedLong) = CarInstrumentsTabView.estimateKinematicG(
            prevSpeedKmh = 40.0,
            speedKmh = 70.0,
            dtSec = 0.5,
            steeringAngleDeg = Double.NaN,
            prevBearingDeg = 0.0,
            bearingDeg = 0.0,
            prevLongG = 0.10f,
            prevLatG = 0f,
        )
        assertTrue("Spike should be rejected rather than climbing: $spikedLong", spikedLong <= 0.10f)

        // GPS NMEA course change supplies lateral G when AutoSDK steeringAngleDeg is NaN
        val (latYaw, _) = CarInstrumentsTabView.estimateKinematicG(
            prevSpeedKmh = 54.0,
            speedKmh = 54.0,
            dtSec = 0.5,
            steeringAngleDeg = Double.NaN,
            prevBearingDeg = 355.0,
            bearingDeg = 10.0,
            prevLongG = 0f,
            prevLatG = 0f,
        )
        assertTrue("Right turn via GPS course must yield positive lateral G: $latYaw", latYaw > 0.05f)

        // When car stops (< 1.5 km/h), G forces decay cleanly toward zero
        val (latStop, longStop) = CarInstrumentsTabView.estimateKinematicG(
            prevSpeedKmh = 2.0,
            speedKmh = 0.0,
            dtSec = 0.5,
            steeringAngleDeg = Double.NaN,
            prevBearingDeg = 90.0,
            bearingDeg = 90.0,
            prevLongG = 0.20f,
            prevLatG = -0.16f,
        )
        assertTrue(latStop > -0.16f && longStop < 0.20f)
    }

    @Test
    fun tdtChannelsDefaultsToSpainListAndFiltersInternationalByDefault() {
        val mixedCountriesJson = """
            {
              "countries": [
                {
                  "name": "Spain",
                  "ambits": [{
                    "name": "Generalistas",
                    "channels": [{
                      "name": "La 1 UHD",
                      "logo": "https://img/la1.png",
                      "options": [{"format": "m3u8", "url": "https://stream/la1.m3u8"}]
                    }]
                  }]
                },
                {
                  "name": "International",
                  "ambits": [{
                    "name": "Int. Europa",
                    "channels": [{
                      "name": "France 24",
                      "logo": "https://img/f24.png",
                      "options": [{"format": "m3u8", "url": "https://stream/f24.m3u8"}]
                    }]
                  }]
                }
              ]
            }
        """.trimIndent()

        // Default TDTChannels parser returns only Spain channels
        val spainOnly = PlusTvView.parseTdtChannelsJson(mixedCountriesJson)
        assertEquals(1, spainOnly.size)
        assertEquals("La 1 UHD", spainOnly[0].name)
        assertEquals("Generalistas", spainOnly[0].category)

        // Generic JSON playlist parser without filter preserves all countries
        val allCountries = PlusTvView.parseJsonPlaylist(mixedCountriesJson)
        assertEquals(2, allCountries.size)

        // Unknown country filter falls back gracefully to returning available channels
        val fallback = PlusTvView.parseTdtChannelsJson(mixedCountriesJson, countryFilter = "UnknownCountry")
        assertEquals(2, fallback.size)

        // Settings defaults customIptvUrl to TDTChannels tv.json
        assertEquals("https://www.tdtchannels.com/lists/tv.json", PlusTvView.TDTCHANNELS_TV_JSON)
        val settingsSrc = locateAppFile("src/main/java/com/andrerinas/openheadunit/utils/Settings.kt").readText()
        assertTrue(
            "Settings customIptvUrl must default to TDTCHANNELS_TV_JSON",
            settingsSrc.contains("prefs.getString(") && settingsSrc.contains("PlusTvView.TDTCHANNELS_TV_JSON"),
        )
    }

    @Test
    fun powerRegenBarProgressiveScaleMakesLowKwClearlyVisible() {
        assertEquals(0f, PowerRegenBarView.computeVisualFraction(0.0), 0.001f)
        assertTrue(
            "6.8 kW must show visible positive deflection",
            PowerRegenBarView.computeVisualFraction(6.8, 220f) >= 0.10f,
        )
        assertTrue(
            "-8.0 kW regen must show visible negative deflection",
            PowerRegenBarView.computeVisualFraction(-8.0, 220f) <= -0.20f,
        )
        assertEquals(1.0f, PowerRegenBarView.computeVisualFraction(220.0, 220f), 0.001f)
    }

    @Test
    fun vhalCompassCloudAndPassiveAaSensorsBehaveCleanly() {
        // VHAL normalization helpers
        assertEquals(24.5, SafeVhalReadOnlyProbe.normalizeChargeRateKw(24_500_000.0), 0.01)
        assertTrue(SafeVhalReadOnlyProbe.normalizeChargeRateKw(900_000_000.0).isNaN())
        assertEquals(2.55, SafeVhalReadOnlyProbe.normalizeTyrePressureBar(255.0), 0.01)
        assertTrue(SafeVhalReadOnlyProbe.normalizeTyrePressureBar(10.0).isNaN())
        assertEquals(412.0, SafeVhalReadOnlyProbe.normalizeRangeKm(412_000.0), 0.01)
        assertEquals(19, SafeVhalReadOnlyProbe.READ_ONLY_WHITELIST.size)

        // Strict read-only invariant: VHAL probe never invokes setters or private carcontrol
        val vhalSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/SafeVhalReadOnlyProbe.kt").readText()
        assertFalse(vhalSrc.contains("setFloatProperty"))
        assertFalse(vhalSrc.contains("setIntProperty"))
        assertFalse(vhalSrc.contains("setBooleanProperty"))
        assertFalse(vhalSrc.contains("com.leapmotor.carcontrol"))

        // Hardware magnetic compass helper
        val heading = SafeDeviceSensorsProbe.computeCompassHeadingDeg(
            gx = 0.0,
            gy = 0.0,
            gz = 9.81,
            mx = 0.0,
            my = 25.0,
            mz = -40.0,
            hasGravity = true,
        )
        assertTrue("Valid magnetic sample must compute [0, 360) heading: $heading", heading in 0.0..360.0)

        // New passive Android Auto sensor events instantiate and serialize cleanly
        val odoEvt = com.andrerinas.openheadunit.aap.protocol.messages.OdometerSensorEvent(12345.6, 18.4)
        val cmpEvt = com.andrerinas.openheadunit.aap.protocol.messages.CompassSensorEvent(90.0, 1.5, -0.5)
        val envEvt = com.andrerinas.openheadunit.aap.protocol.messages.EnvironmentSensorEvent(18.5, 1013.2)
        val hvacEvt = com.andrerinas.openheadunit.aap.protocol.messages.HvacSensorEvent(22.0, 20.5)
        val drEvt = com.andrerinas.openheadunit.aap.protocol.messages.DeadReckoningSensorEvent(-12.5, 55.0)
        val doorEvt = com.andrerinas.openheadunit.aap.protocol.messages.DoorSensorEvent(true, booleanArrayOf(true, false, false, false))
        val lightEvt = com.andrerinas.openheadunit.aap.protocol.messages.LightSensorEvent(2, 1)
        assertTrue(odoEvt.data.isNotEmpty())
        assertTrue(cmpEvt.data.isNotEmpty())
        assertTrue(envEvt.data.isNotEmpty())
        assertTrue(hvacEvt.data.isNotEmpty())
        assertTrue(drEvt.data.isNotEmpty())
        assertTrue(doorEvt.data.isNotEmpty())
        assertTrue(lightEvt.data.isNotEmpty())
        assertEquals(com.andrerinas.openheadunit.aap.protocol.proto.Sensors.SensorType.ODOMETER_VALUE, odoEvt.sensorType)
        assertEquals(com.andrerinas.openheadunit.aap.protocol.proto.Sensors.SensorType.LIGHT_VALUE, lightEvt.sensorType)

        // Extended CloudEnrichSnapshot preserves new telemetry fields
        val ce = CompanionBridgeHost.CloudEnrichSnapshot(
            preciseSocPct = 78.4,
            batteryVoltageV = 398.2,
            batteryCurrentA = -42.0,
            batteryThermalRequest = 1,
            speedLimitKmh = 120.0,
            speedLimitActive = true,
            locked = true,
            powerOn = true,
        )
        assertEquals(78.4, ce.preciseSocPct, 0.01)
        assertEquals(120.0, ce.speedLimitKmh, 0.01)
        assertTrue(ce.locked == true)
    }
}

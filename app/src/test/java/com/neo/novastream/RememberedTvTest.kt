package com.neo.novastream

import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
import com.neo.novastream.player.RememberedTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remembered TV acceptance (Mohammed, 2026-12-25): router with
 * separate 2.4GHz/5GHz Wi-Fi names; phone and TV on either band
 * must cast direct to the remembered TV without SSDP search.
 * Real bands are unavailable in CI, so band/subnet combos are
 * proven with address fakes and the reachability decision is
 * proven with injected step outcomes; the GT 6 + TV check is
 * the real-band proof.
 */
class RememberedTvTest {

    private fun tv(
        ip: String,
        udn: String = "uuid:samsung-7-series",
        name: String = "[TV] Samsung 7 Series (58)",
    ) = Dlna.Device(
        name = name,
        location = "http://$ip:9197/dmr",
        avTransportUrl = "http://$ip:9197/upnp/control/AVTransport1",
        renderingControlUrl = "http://$ip:9197/upnp/control/RenderingControl1",
        manufacturer = "Samsung",
        connectionManagerUrl = "http://$ip:9197/upnp/control/ConnectionManager1",
        udn = udn,
    )

    @Test
    fun rememberedRoundTripAndForget() {
        val device = tv("192.168.1.50")
        val decoded = RememberedTv.decode(RememberedTv.encode(device))
        assertEquals(device, decoded)
        // Forget = empty storage restores search-only.
        assertNull(RememberedTv.decode(""))
        // Re-pair re-remembers.
        assertEquals(
            device,
            RememberedTv.decode(RememberedTv.encode(decoded!!)),
        )
        // Public control URLs never resurrect from storage.
        val evil = device.copy(
            avTransportUrl = "http://8.8.8.8/control",
        )
        assertNull(RememberedTv.decode(RememberedTv.encode(evil)))
        // No credentials in what is stored.
        val stored = RememberedTv.encode(device)
        assertFalse(stored.contains("password", ignoreCase = true))
        assertFalse(Dlna.urlCarriesCredentials(device.avTransportUrl))
    }

    @Test
    fun discoveryRefreshHandlesTvIpChange() {
        val remembered = tv("192.168.1.50")
        val moved = tv("192.168.1.77")
        assertTrue(RememberedTv.isSameTv(remembered, moved))
        assertEquals(
            moved,
            RememberedTv.refreshed(remembered, listOf(moved)),
        )
        // Discovery finding nothing keeps the remembered TV
        // castable direct -- the whole point across bands.
        assertNull(RememberedTv.refreshed(remembered, emptyList()))
        // A different TV does not overwrite the remembered one.
        val other = tv("192.168.1.60", udn = "uuid:other-tv")
        assertFalse(RememberedTv.isSameTv(remembered, other))
        assertNull(RememberedTv.refreshed(remembered, listOf(other)))
    }

    @Test
    fun manualAddressValidation() {
        assertEquals(
            "192.168.1.50",
            RememberedTv.validateAddress("192.168.1.50"),
        )
        assertEquals(
            "192.168.1.50",
            RememberedTv.validateAddress(" http://192.168.1.50:9197/dmr "),
        )
        assertEquals(
            "10.0.0.9",
            RememberedTv.validateAddress("10.0.0.9"),
        )
        assertEquals(
            "samsung-tv.local",
            RememberedTv.validateAddress("samsung-tv.local"),
        )
        assertNull(RememberedTv.validateAddress(""))
        assertNull(RememberedTv.validateAddress("not an address"))
        assertNull(RememberedTv.validateAddress("999.1.1.1"))
        assertNull(RememberedTv.validateAddress("8.8.8.8"))
        assertTrue(
            RememberedTv.manualCandidateUrls("192.168.1.50")
                .all { it.startsWith("http://192.168.1.50:") },
        )
    }

    @Test
    fun bothBandCombosPickReachableRelayAddress() {
        // Same subnet (bands bridged): phone 2.4 / TV 5 and
        // phone 5 / TV 2.4 both advertise the phone Wi-Fi IP.
        val phone24 = listOf("wlan0" to "192.168.1.20")
        val phone5 = listOf("wlan0" to "192.168.1.21")
        assertEquals(
            "192.168.1.20",
            DlnaRelay.pickLanAddressFor("192.168.1.50", phone24),
        )
        assertEquals(
            "192.168.1.21",
            DlnaRelay.pickLanAddressFor("192.168.1.50", phone5),
        )
        // Separate subnets per band, router allows unicast both
        // ways: phone on 192.168.2.x, TV on 192.168.1.x and the
        // reverse -- the phone's own address is advertised so
        // the router can route the TV's fetch back.
        assertEquals(
            "192.168.2.20",
            DlnaRelay.pickLanAddressFor(
                "192.168.1.50",
                listOf("wlan0" to "192.168.2.20"),
            ),
        )
        assertEquals(
            "192.168.1.20",
            DlnaRelay.pickLanAddressFor(
                "192.168.2.50",
                listOf("wlan0" to "192.168.1.20"),
            ),
        )
        // Multi-interface: the TV-subnet address wins.
        assertEquals(
            "192.168.1.20",
            DlnaRelay.pickLanAddressFor(
                "192.168.1.50",
                listOf(
                    "wlan0" to "192.168.2.20",
                    "eth0" to "192.168.1.20",
                ),
            ),
        )
        // VPN/mobile addresses are never advertised to the TV.
        assertNull(
            DlnaRelay.pickLanAddressFor(
                "192.168.1.50",
                listOf("tun0" to "10.8.0.2", "rmnet0" to "10.0.0.5"),
            ),
        )
    }

    @Test
    fun reachabilityFailuresAreIdentifiedPlainly() {
        val notFound = RememberedTv.checkResult(false, false, false)
        assertFalse(notFound.found)
        assertTrue(notFound.guidance().contains("Check the address"))

        val noCommands = RememberedTv.checkResult(true, false, false)
        assertTrue(noCommands.found)
        assertFalse(noCommands.commands)
        assertTrue(noCommands.guidance().contains("blocking"))

        val noFetch = RememberedTv.checkResult(true, true, false)
        assertTrue(noFetch.commands)
        assertFalse(noFetch.fetch)
        assertTrue(noFetch.guidance().contains("2.4GHz and 5GHz"))
        assertTrue(noFetch.guidance().contains("isolation"))
        assertTrue(
            noFetch.guidance()
                .contains("can't override router isolation"),
        )

        val allGood = RememberedTv.checkResult(true, true, true)
        assertTrue(allGood.allGood)
        assertEquals("All good — ready to cast.", allGood.guidance())
    }

    @Test
    fun deviceDescriptionParsesUdn() {
        val xml = """
            <root><device>
            <friendlyName>[TV] Samsung 7 Series (58)</friendlyName>
            <manufacturer>Samsung</manufacturer>
            <UDN>uuid:samsung-7-series</UDN>
            <serviceList><service>
            <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/upnp/control/AVTransport1</controlURL>
            </service></serviceList>
            </device></root>
        """.trimIndent()
        val device = Dlna.parseDeviceDescription(
            "http://192.168.1.50:9197/dmr", xml,
        )
        assertEquals("uuid:samsung-7-series", device?.udn)
        assertEquals(
            "http://192.168.1.50:9197/upnp/control/AVTransport1",
            device?.avTransportUrl,
        )
    }
}

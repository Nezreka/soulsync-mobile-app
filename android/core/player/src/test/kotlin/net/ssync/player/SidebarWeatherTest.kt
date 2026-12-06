package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarWeatherTest {
    @Test fun `the holiday windows match the web's`() {
        assertEquals(HolidayId.HALLOWEEN, Holidays.on(2026, 10, 24)?.id)
        assertTrue(Holidays.on(2026, 10, 31)!!.isDay)
        assertNull(Holidays.on(2026, 10, 23))
        assertEquals(HolidayId.CHRISTMAS, Holidays.on(2026, 12, 18)?.id)
        assertTrue(Holidays.on(2026, 12, 24)!!.isDay)
        assertNull(Holidays.on(2026, 12, 6))
        assertEquals(HolidayId.NEW_YEAR, Holidays.on(2026, 12, 31)?.id)
        assertEquals(HolidayId.NEW_YEAR, Holidays.on(2027, 1, 1)?.id)
        assertEquals(HolidayId.LUNAR_NEW_YEAR, Holidays.on(2026, 2, 16)?.id)
    }

    @Test fun `thanksgiving is national`() {
        // 4th thursday of november 2026 is the 26th
        assertEquals(11 to 26, Holidays.thanksgiving(2026, "us"))
        assertEquals(HolidayId.THANKSGIVING, Holidays.on(2026, 11, 26, "US")?.id)
        assertNull(Holidays.on(2026, 11, 26, "GB"))
        // 2nd monday of october 2026 is the 12th
        assertEquals(10 to 12, Holidays.thanksgiving(2026, "CA"))
    }

    @Test fun `the payload reads, and weather that's off is nothing`() {
        val body = """{"success":true,"enabled":true,"units":"celsius","scene":"snow","holidays":true,
            "location":{"name":"Oslo","country_code":"NO"},
            "snapshot":{"utc_offset_seconds":3600,"current":{"temp":-2.4,"condition":"Snow","is_day":0}}}"""
        val w = SidebarWeather.parse(body)!!
        assertEquals("snow", w.scene)
        assertEquals("-2°", w.tempLabel)
        assertFalse(w.isDay)
        assertEquals("NO", w.countryCode)
        assertNull(SidebarWeather.parse("""{"success":true,"enabled":false,"scene":null,"snapshot":null}"""))
        assertNull(SidebarWeather.parse("not json"))
    }

    @Test fun `decorations off means no holiday`() {
        val w = SidebarWeather("clear", 30.0, "Clear", true, "fahrenheit", false, 0, "US")
        assertNull(w.holiday(java.time.LocalDate.of(2026, 12, 25).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toEpochMilli()))
    }

    @Test
    fun `an overcast day the server calls clear draws clouds, not a sun`() {
        val overcast = SidebarWeather.parse("""{"scene":"clear","snapshot":{"current":{"temp":40,"condition":"Overcast","is_day":true,"weather_code":3,"cloud_cover":100},"utc_offset_seconds":-28800},"units":"fahrenheit","holidays":true}""")!!
        assertTrue(overcast.cloudy)
        val sunny = SidebarWeather.parse("""{"scene":"clear","snapshot":{"current":{"temp":70,"is_day":true,"weather_code":0,"cloud_cover":5}}}""")!!
        assertFalse(sunny.cloudy)
        val rainy = SidebarWeather.parse("""{"scene":"rain","snapshot":{"current":{"weather_code":3,"cloud_cover":100}}}""")!!
        assertFalse(rainy.cloudy)
    }
}

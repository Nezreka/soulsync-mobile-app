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

    @Test
    fun `parses full sky fields from GET api weather`() {
        val body = """{"success":true,"enabled":true,"units":"fahrenheit","scene":"rain","holidays":true,
            "location":{"name":"Seattle","latitude":47.61,"longitude":-122.33,"country_code":"US"},
            "snapshot":{"utc_offset_seconds":-28800,
              "current":{"temp":52.3,"condition":"Rain","weather_code":63,"is_day":false,"cloud_cover":92,"wind_speed":18.5,"wind_gusts":29.0,"wind_direction":240,"precipitation":2.1},
              "daily":[{"date":"2026-10-06","sunrise":"2026-10-06T07:14","sunset":"2026-10-06T18:42"}]}}"""
        val w = SidebarWeather.parse(body)!!
        assertEquals(63, w.weatherCode)
        assertEquals(92, w.cloudCover)
        assertEquals(18.5, w.windSpeed!!, 1e-6)
        assertEquals(29.0, w.windGusts!!, 1e-6)
        assertEquals(240.0, w.windDirection!!, 1e-6)
        assertEquals(2.1, w.precipitation!!, 1e-6)
        assertEquals("2026-10-06T07:14", w.sunrise)
        assertEquals("2026-10-06T18:42", w.sunset)
        assertEquals(47.61, w.latitude, 1e-6)
        assertEquals(false, w.isDayProvided)
    }

    @Test
    fun `halloween is the last week of october, the 31st the big night`() {
        assertNull(Holidays.on(2026, 10, 23, "US"))
        assertEquals(HolidayId.HALLOWEEN, Holidays.on(2026, 10, 24, "US")?.id)
        assertEquals(1.0, Holidays.on(2026, 10, 31, "US")!!.moment, 0.0)
        assertEquals(0.0, Holidays.on(2026, 10, 30, "US")!!.moment, 0.0)
        assertNull(Holidays.on(2026, 11, 1, "US"))
    }

    @Test
    fun `thanksgiving matches US and Canada windows and nowhere else`() {
        assertEquals(11 to 26, Holidays.thanksgiving(2026, "US"))
        assertEquals(11 to 25, Holidays.thanksgiving(2027, "US"))
        assertEquals(10 to 12, Holidays.thanksgiving(2026, "CA"))
        assertNull(Holidays.thanksgiving(2026, "DE"))
        assertEquals(HolidayId.THANKSGIVING, Holidays.on(2026, 11, 23, "US")?.id)
        assertEquals(HolidayId.THANKSGIVING, Holidays.on(2026, 11, 27, "US")?.id)
        assertNull(Holidays.on(2026, 11, 28, "US"))
        assertEquals(HolidayId.THANKSGIVING, Holidays.on(2026, 10, 12, "CA")?.id)
        assertNull(Holidays.on(2026, 11, 26, "GB"))
    }

    @Test
    fun `lunar new year runs from the eve through the first days from the table`() {
        assertNull(Holidays.on(2026, 2, 15, "US"))
        assertEquals(HolidayId.LUNAR_NEW_YEAR, Holidays.on(2026, 2, 16, "US")?.id)
        assertTrue(Holidays.on(2026, 2, 17, "US")!!.isDay)
        assertEquals(HolidayId.LUNAR_NEW_YEAR, Holidays.on(2026, 2, 21, "US")?.id)
        assertNull(Holidays.on(2026, 2, 22, "US"))
        assertEquals(HolidayId.LUNAR_NEW_YEAR, Holidays.on(2028, 1, 26, "US")?.id)
        assertNull(Holidays.on(2041, 2, 1, "US"))
        assertNull(Holidays.on(2026, 7, 14, "US"))
    }

    @Test
    fun `localDate is the location's date, not the viewer's`() {
        // 03:00 utc on nov 1 is still oct 31 evening in los angeles
        val now = java.time.Instant.parse("2026-11-01T03:00:00Z").toEpochMilli()
        assertEquals(Triple(2026, 10, 31), Holidays.localDate(-25200, now))
        assertEquals(Triple(2026, 11, 1), Holidays.localDate(0, now))
    }

    @Test
    fun `christmas, christmas day snow, new year and fireworks levels`() {
        assertNull(Holidays.on(2026, 12, 17, "US"))
        assertEquals(HolidayId.CHRISTMAS, Holidays.on(2026, 12, 18, "US")?.id)
        assertTrue(Holidays.on(2026, 12, 24, "US")!!.isDay)
        assertTrue(Holidays.on(2026, 12, 25, "US")!!.isDay)
        assertFalse(Holidays.on(2026, 12, 26, "US")!!.isDay)
        assertNull(Holidays.on(2026, 12, 27, "US"))

        assertTrue(Holidays.isChristmasDay(12, 25))
        assertFalse(Holidays.isChristmasDay(12, 24))

        assertNull(Holidays.on(2026, 12, 30, "US"))
        assertEquals(HolidayId.NEW_YEAR, Holidays.on(2026, 12, 31, "US")?.id)
        assertTrue(Holidays.on(2026, 12, 31, "US")!!.isDay)
        assertEquals(HolidayId.NEW_YEAR, Holidays.on(2027, 1, 1, "US")?.id)
        assertNull(Holidays.on(2027, 1, 2, "US"))

        assertEquals(0.35, Holidays.fireworksLevel(12, 31, 21 * 60), 1e-6)
        assertEquals(1.0, Holidays.fireworksLevel(12, 31, 23 * 60 + 45), 1e-6)
        assertEquals(1.0, Holidays.fireworksLevel(1, 1, 15), 1e-6)
        assertEquals(0.35, Holidays.fireworksLevel(1, 1, 45), 1e-6)
    }
}

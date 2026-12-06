package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * the sky over the sidebar, as the manager's sidebar paints it: the server's
 * weather for this profile (GET /api/weather) and the holiday, if one is on.
 * the scene is the server's word (rain, snow, wind, clear); the holiday is
 * worked out here from the location's own calendar date, like the web's
 * webui/src/shell/holidays.ts.
 */
data class SidebarWeather(
    /** rain | snow | wind | clear */
    val scene: String,
    val temp: Double?,
    val condition: String?,
    val isDay: Boolean,
    /** fahrenheit | celsius */
    val units: String,
    /** the manager's "holiday decorations" switch */
    val holidaysOn: Boolean,
    val utcOffsetSeconds: Int,
    val countryCode: String?,
    /** open-meteo's code: 2 partly cloudy, 3 overcast, 45/48 fog */
    val weatherCode: Int? = null,
    val cloudCover: Int? = null,
) {
    /**
     * a grey day the server still calls "clear" (it only splits out rain, snow and
     * wind): clouds, not a sun under the word Overcast
     */
    val cloudy: Boolean
        get() = scene == "clear" && (weatherCode in CLOUD_CODES || (cloudCover ?: 0) >= 70)

    val tempLabel: String?
        get() = temp?.let { "${Math.round(it)}°" }

    /** the holiday on the location's local date, when decorations are on */
    fun holiday(nowMs: Long = System.currentTimeMillis()): Holiday? {
        if (!holidaysOn) return null
        val (y, m, d) = Holidays.localDate(utcOffsetSeconds, nowMs)
        return Holidays.on(y, m, d, countryCode)
    }

    companion object {
        private val CLOUD_CODES = setOf(2, 3, 45, 48)
        private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

        /** null when weather is off, not set up, or unreadable */
        fun parse(body: String): SidebarWeather? = runCatching {
            val root = lenient.parseToJsonElement(body).jsonObject
            val scene = (root["scene"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val snap = root["snapshot"] as? JsonObject ?: return null
            val cur = snap["current"] as? JsonObject ?: return null
            val location = root["location"] as? JsonObject
            SidebarWeather(
                scene = scene,
                temp = (cur["temp"] as? JsonPrimitive)?.doubleOrNull,
                condition = (cur["condition"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
                isDay = (cur["is_day"] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.intOrNull == 1) } ?: true,
                units = (root["units"] as? JsonPrimitive)?.content ?: "fahrenheit",
                holidaysOn = (root["holidays"] as? JsonPrimitive)?.booleanOrNull ?: false,
                utcOffsetSeconds = (snap["utc_offset_seconds"] as? JsonPrimitive)?.intOrNull ?: 0,
                countryCode = (location?.get("country_code") as? JsonPrimitive)?.takeIf { it.isString }?.content,
                weatherCode = (cur["weather_code"] as? JsonPrimitive)?.intOrNull,
                cloudCover = (cur["cloud_cover"] as? JsonPrimitive)?.intOrNull,
            )
        }.getOrNull()
    }
}

enum class HolidayId { HALLOWEEN, THANKSGIVING, CHRISTMAS, NEW_YEAR, LUNAR_NEW_YEAR }

/** [isDay] the day itself (or its eve, where the eve is the big night): more of everything */
data class Holiday(val id: HolidayId, val label: String, val isDay: Boolean)

/** the same windows as the web's holidays.ts: about a week, so it stays a treat */
object Holidays {
    private val LUNAR_NEW_YEAR = mapOf(
        2026 to (2 to 17), 2027 to (2 to 6), 2028 to (1 to 26), 2029 to (2 to 13), 2030 to (2 to 3),
        2031 to (1 to 23), 2032 to (2 to 11), 2033 to (1 to 31), 2034 to (2 to 19), 2035 to (2 to 8),
        2036 to (1 to 28), 2037 to (2 to 15), 2038 to (2 to 4), 2039 to (1 to 24), 2040 to (2 to 12),
    )

    private fun dayNumber(y: Int, m: Int, d: Int): Long =
        java.time.LocalDate.of(y, m, d).toEpochDay()

    /** the nth weekday of a month (java DayOfWeek value, monday = 1), 1-based n */
    private fun nthWeekday(y: Int, m: Int, dayOfWeek: java.time.DayOfWeek, n: Int): Int {
        val first = java.time.LocalDate.of(y, m, 1)
        val shift = (dayOfWeek.value - first.dayOfWeek.value + 7) % 7
        return 1 + shift + (n - 1) * 7
    }

    fun thanksgiving(year: Int, countryCode: String?): Pair<Int, Int>? = when (countryCode?.uppercase()) {
        "US" -> 11 to nthWeekday(year, 11, java.time.DayOfWeek.THURSDAY, 4)
        "CA" -> 10 to nthWeekday(year, 10, java.time.DayOfWeek.MONDAY, 2)
        else -> null
    }

    fun on(y: Int, m: Int, d: Int, countryCode: String? = null): Holiday? {
        val today = dayNumber(y, m, d)
        val halloween = dayNumber(y, 10, 31)
        if (today in (halloween - 7)..halloween) {
            return Holiday(HolidayId.HALLOWEEN, "Halloween", today == halloween)
        }
        thanksgiving(y, countryCode)?.let { (tm, td) ->
            val day = dayNumber(y, tm, td)
            if (today in (day - 3)..(day + 1)) return Holiday(HolidayId.THANKSGIVING, "Thanksgiving", today == day)
        }
        if (m == 12 && d in 18..26) return Holiday(HolidayId.CHRISTMAS, "Christmas", d == 24 || d == 25)
        if ((m == 12 && d == 31) || (m == 1 && d == 1)) return Holiday(HolidayId.NEW_YEAR, "New Year's", m == 12)
        LUNAR_NEW_YEAR[y]?.let { (lm, ld) ->
            val day = dayNumber(y, lm, ld)
            if (today in (day - 1)..(day + 4)) {
                return Holiday(HolidayId.LUNAR_NEW_YEAR, "Lunar New Year", today == day - 1 || today == day)
            }
        }
        return null
    }

    /** the location's calendar date from the server's utc offset */
    fun localDate(utcOffsetSeconds: Int, nowMs: Long): Triple<Int, Int, Int> {
        val d = java.time.Instant.ofEpochMilli(nowMs + utcOffsetSeconds * 1000L)
            .atZone(java.time.ZoneOffset.UTC).toLocalDate()
        return Triple(d.year, d.monthValue, d.dayOfMonth)
    }
}

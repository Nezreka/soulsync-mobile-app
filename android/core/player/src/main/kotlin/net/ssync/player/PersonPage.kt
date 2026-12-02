package net.ssync.player

/**
 * the person page's filmography logic, the same rules as the web page
 * (webui -lib/people.ts): department tabs from every job a person had,
 * the sorts, the filters, career at a glance and their age.
 */
object PersonPage {
    /** a score worth comparing: a 10 from four votes isn't their best work */
    const val RATED_MIN_VOTES = 50

    enum class Sort(val label: String) { NEWEST("Newest"), OLDEST("Oldest"), POPULAR("Most popular"), RATED("Best rated") }

    enum class Show(val label: String) { ALL("Everything"), OWNED("In your library"), MISSING("Not yet"), MOVIE("Movies"), SHOW("TV") }

    data class Tab(val department: String, val count: Int)

    data class Career(
        val first: Int?,
        val last: Int?,
        val movies: Int,
        val shows: Int,
        val upcoming: Int,
        val best: PersonCredit?,
    )

    fun isShow(c: PersonCredit) = c.kind == "show" || c.kind == "tv"

    fun departmentsOf(c: PersonCredit): List<String> {
        val out = c.jobs.map { it.department }.filter { it.isNotBlank() }
        return (out.ifEmpty { listOf(c.department ?: "Acting") }).distinct()
    }

    /** what they did in one department, for the card's subtitle */
    fun roleIn(c: PersonCredit, department: String?): String? {
        if (department == null) return c.role
        val words = c.jobs.filter { it.department == department }.mapNotNull { it.role?.takeIf(String::isNotBlank) }
            .distinct().joinToString(", ")
        return words.ifBlank { if (c.department == department) c.role else null }
    }

    /** the department tabs, biggest first, acting first when it's there */
    fun tabs(credits: List<PersonCredit>): List<Tab> {
        val counts = linkedMapOf<String, Int>()
        for (c in credits) for (d in departmentsOf(c)) counts[d] = (counts[d] ?: 0) + 1
        return counts.map { Tab(it.key, it.value) }.sortedWith(
            compareByDescending<Tab> { it.department == "Acting" }.thenByDescending { it.count }.thenBy { it.department },
        )
    }

    fun filter(credits: List<PersonCredit>, department: String?, show: Show): List<PersonCredit> =
        credits.filter { c ->
            if (department != null && department !in departmentsOf(c)) return@filter false
            when (show) {
                Show.ALL -> true
                Show.OWNED -> c.libraryId != null
                Show.MISSING -> c.libraryId == null
                Show.MOVIE -> !isShow(c)
                Show.SHOW -> isShow(c)
            }
        }

    // no date yet sorts as the newest thing: it hasn't come out
    private fun dateKey(c: PersonCredit): String = c.date ?: c.yearText?.let { "$it-00-00" } ?: "9999-99-99"

    private fun ratedScore(c: PersonCredit): Double = if (c.votes >= RATED_MIN_VOTES) c.rating ?: 0.0 else 0.0

    fun sort(credits: List<PersonCredit>, sort: Sort): List<PersonCredit> = when (sort) {
        Sort.POPULAR -> credits.sortedByDescending { it.popularity }
        Sort.RATED -> credits.sortedWith(compareByDescending<PersonCredit> { ratedScore(it) }.thenByDescending { it.votes })
        Sort.OLDEST -> credits.sortedBy { dateKey(it) }
        Sort.NEWEST -> credits.sortedByDescending { dateKey(it) }
    }

    fun career(credits: List<PersonCredit>): Career {
        val released = credits.filter { !it.upcoming }
        val years = released.mapNotNull { it.yearText?.toIntOrNull() }.filter { it > 1800 }
        val best = released.filter { it.votes >= RATED_MIN_VOTES && (it.rating ?: 0.0) > 0 }
            .sortedWith(compareByDescending<PersonCredit> { it.rating ?: 0.0 }.thenByDescending { it.votes })
            .firstOrNull()
        return Career(
            first = years.minOrNull(),
            last = years.maxOrNull(),
            movies = credits.count { !isShow(it) },
            shows = credits.count { isShow(it) },
            upcoming = credits.count { it.upcoming },
            best = best,
        )
    }

    /** age at death or today (y, m, d); null without a birthday */
    fun age(birthday: String?, deathday: String?, today: Triple<Int, Int, Int>): Int? {
        val b = birthday?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: return null
        val e = deathday?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }
            ?: listOf(today.first, today.second, today.third)
        var age = e[0] - b[0]
        if (e[1] < b[1] || (e[1] == b[1] && e[2] < b[2])) age -= 1
        return age.takeIf { it >= 0 }
    }

    /** "1994–2024", or "1994–now" for someone still working */
    fun yearsActive(first: Int?, last: Int?, alive: Boolean, thisYear: Int): String? {
        if (first == null || last == null) return null
        if (first == last) return first.toString()
        return if (alive && last >= thisYear - 1) "$first–now" else "$first–$last"
    }

    /** the card's line: when, then the job in the tab it sits in */
    fun subtitle(c: PersonCredit, department: String?): String {
        val whenText = when {
            c.upcoming -> "Coming " + (c.date?.let(::monthYear) ?: c.yearText.orEmpty())
            c.yearText != null -> c.yearText!!
            else -> "Date to come"
        }
        return listOfNotNull(whenText, roleIn(c, department)?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "Mar 2027" from 2027-03-14 */
    fun monthYear(date: String): String? {
        val p = date.split("-")
        val y = p.getOrNull(0)?.takeIf { it.length == 4 } ?: return null
        val m = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return y
        return "${MONTHS[m - 1]} $y"
    }

    /** up next's line: where you are in it */
    fun upNextLine(t: PersonTitle): String {
        val w = t.watch
        val words = when {
            w?.state == "started" && t.kind == "show" && (w.episodes ?: 0) > 0 ->
                "${w.episodesWatched ?: 0} of ${w.episodes} episodes"
            w?.state == "started" -> "Keep watching"
            t.kind == "show" && (w?.episodes ?: 0) > 0 -> "${w?.episodes} episodes"
            else -> "Not watched yet"
        }
        return listOfNotNull(t.yearText, words).joinToString(" · ")
    }
}

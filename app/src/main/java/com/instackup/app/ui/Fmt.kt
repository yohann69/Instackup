package com.instackup.app.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object Fmt {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, Locale.FRENCH)
    private val FULL = f("d MMM yyyy 'à' HH:mm")
    private val DAY = f("d MMMM yyyy")
    private val SHORT = f("d MMM yyyy")
    private val MONTH = f("MMMM yyyy")
    private val MONTH_SHORT = f("MMM yy")
    private val TIME = f("HH:mm")

    private fun at(ts: Long): ZonedDateTime = Instant.ofEpochMilli(ts).atZone(zone)
    fun full(ts: Long): String = if (ts <= 0) "" else at(ts).format(FULL)
    fun day(ts: Long): String = if (ts <= 0) "" else at(ts).format(DAY)
    fun time(ts: Long): String = at(ts).format(TIME)
    fun month(ts: Long): String = at(ts).format(MONTH).replaceFirstChar { it.uppercase() }
    fun monthShort(ts: Long): String = at(ts).format(MONTH_SHORT)
    fun monthKey(ts: Long): Int = at(ts).let { it.year * 12 + it.monthValue }
    fun sameDay(a: Long, b: Long) = at(a).toLocalDate() == at(b).toLocalDate()

    /** « 5 h », « 3 j », « 2 sem », puis la date. */
    fun ago(ts: Long): String {
        if (ts <= 0) return ""
        val now = ZonedDateTime.now(zone)
        val t = at(ts)
        val h = ChronoUnit.HOURS.between(t, now)
        val d = ChronoUnit.DAYS.between(t.toLocalDate(), LocalDate.now(zone))
        return when {
            h < 1 -> "${ChronoUnit.MINUTES.between(t, now).coerceAtLeast(1)} min"
            h < 24 -> "$h h"
            d < 7 -> "$d j"
            d < 35 -> "${d / 7} sem"
            else -> t.format(SHORT)
        }
    }

    fun num(n: Int): String = String.format(Locale.FRENCH, "%,d", n)
    fun dur(ms: Int): String = String.format(Locale.FRENCH, "%d:%02d", ms / 60000, ms / 1000 % 60)
}

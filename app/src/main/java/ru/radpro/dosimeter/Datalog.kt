package ru.radpro.dosimeter

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

data class LogPoint(val ts: Long, val cpm: Double)

/**
 * Терпимый разбор ответа GET datalog.
 * Записи разделяются '\n' или ';', поля — запятой: "<время>,<значение>".
 * Время — Unix-секунды (или ISO-8601). Значение — число импульсов за интервал записи
 * либо накопленный счётчик (определяется автоматически) → пересчитывается в CPM.
 */
object DatalogParser {

    fun parse(raw: String): List<LogPoint> {
        val rows = ArrayList<Pair<Long, Double>>()
        for (rec in raw.split('\n', ';')) {
            val f = rec.trim().split(',').map { it.trim() }
            if (f.size < 2) continue
            val t = parseTime(f[0]) ?: continue
            val v = f[1].toDoubleOrNull() ?: continue
            rows += t to v
        }
        if (rows.isEmpty()) return emptyList()
        rows.sortBy { it.first }
        if (rows.size == 1) return listOf(LogPoint(rows[0].first, rows[0].second))

        val cumulative = rows.size >= 5 &&
            rows.zipWithNext().all { (a, b) -> b.second >= a.second } &&
            rows.last().second > rows.first().second

        val diffs = rows.zipWithNext { a, b -> b.first - a.first }.filter { it > 0 }.sorted()
        val nominal = diffs.getOrNull(diffs.size / 2)?.toDouble() ?: 60.0

        val out = ArrayList<LogPoint>(rows.size)
        for (i in rows.indices) {
            val (t, v) = rows[i]
            val count: Double
            var dt: Double
            if (cumulative) {
                if (i == 0) continue
                count = v - rows[i - 1].second
                dt = (t - rows[i - 1].first).toDouble()
            } else {
                count = v
                dt = if (i > 0) (t - rows[i - 1].first).toDouble() else nominal
                if (dt > nominal * 2) dt = nominal // пропуск в записях (прибор был выключен)
            }
            if (dt <= 0) continue
            out += LogPoint(t, count * 60.0 / dt)
        }
        return out
    }

    private fun parseTime(s: String): Long? {
        s.toLongOrNull()?.let {
            if (it < 946_684_800L) return null           // раньше 2000 года — не метка времени
            return if (it > 100_000_000_000L) it / 1000 else it
        }
        runCatching { return Instant.parse(s).epochSecond }
        runCatching { return LocalDateTime.parse(s.replace(' ', 'T')).toEpochSecond(ZoneOffset.UTC) }
        return null
    }
}

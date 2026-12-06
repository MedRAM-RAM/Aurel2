package com.aurel.home

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Release names with known answers, taken from the test suites of Sonarr (GPL-3.0, Parser fixtures) and
 * GuessIt (LGPL-3.0, movies.yml / episodes.yml): thousands of real scene, anime and daily-show names.
 * The test prints what fails and holds the pass rate above the level reached so far.
 */
class ParserCorpusTest {
    private fun rows(name: String) = javaClass.getResourceAsStream("/corpus/$name")!!.bufferedReader().readLines()
        .filter { it.isNotBlank() }.map { it.split('\t') }

    private class Result(val kind: String, val name: String, val ok: Boolean, val why: String)

    private var year = ""
    private fun titleOk(got: String, want: String): Boolean {
        val g = MediaNameCore.normalize(got); val w = MediaNameCore.normalize(want)
        // Sonarr keeps a year or a country in the series title ("Series Title 2010"); Aurel keeps the year apart.
        return w.isEmpty() || g == w || w == g + year || w.startsWith(g) && w.drop(g.length).matches(Regex("""(19|20)\d{2}|us|uk"""))
    }

    private fun run(): List<Result> {
        val out = mutableListOf<Result>()
        for (r in rows("sonarr_cases.tsv")) {
            val (kind, name, title) = r
            val p = MediaNameCore.parse(name.substringAfterLast('/').substringAfterLast('\\'))
            year = p.year?.toString() ?: ""
            val res = when (kind) {
                "single" -> check(titleOk(p.title, title) && p.season == r[3].toInt() && p.episodes == listOf(r[4].toInt()), p)
                "multi" -> check(titleOk(p.title, title) && p.season == r[3].toInt() && p.episodes == r[4].split(',').map(String::toInt), p)
                "daily" -> check(titleOk(p.title, title) && p.date == String.format("%04d-%02d-%02d", r[3].toInt(), r[4].substringBefore('-').toInt(), r[4].substringAfter('-').toInt()), p)
                "abs" -> check(titleOk(p.title, title) && (p.absolute.contains(r[4].toInt()) || (p.season == r[3].toInt() && p.episodes.contains(r[4].toInt()))) , p)
                "season" -> check(titleOk(p.title, title) && p.season == r[3].toInt() && p.episodes.isEmpty(), p)
                else -> continue
            }
            out += Result(kind, name, res.first, res.second)
        }
        for (r in rows("guessit_cases.tsv")) {
            val (kind, path, title) = r
            val parts = path.split('/')
            val p = MediaNameCore.parse(parts.last(), parts.getOrNull(parts.size - 2), parts.getOrNull(parts.size - 3))
            year = p.year?.toString() ?: ""
            val res = when (kind) {
                "gmovie" -> check(titleOk(p.title, title) && (r[3].isEmpty() || p.year == r[3].toInt()) && !p.isSeries, p)
                "gep" -> check(titleOk(p.title, title) && p.season == r[3].toInt() && p.episodes.contains(r[4].toInt()), p)
                else -> continue
            }
            out += Result(kind, path, res.first, res.second)
        }
        return out
    }

    private fun check(ok: Boolean, p: MediaNameCore.Parsed) = ok to "title='${p.title}' year=${p.year} s=${p.season} e=${p.episodes} date=${p.date} abs=${p.absolute}"

    @Test fun corpus() {
        val all = run()
        val report = StringBuilder()
        for ((kind, rs) in all.groupBy { it.kind }) report.append("$kind: ${rs.count { it.ok }}/${rs.size}\n")
        report.append("TOTAL: ${all.count { it.ok }}/${all.size}\n")
        File(System.getProperty("java.io.tmpdir"), "corpus-report.txt").writeText(report.toString() + all.filter { !it.ok }.joinToString("\n") { "FAIL ${it.kind}\t${it.name}\t${it.why}" })
        println(report)
        val rate = all.count { it.ok }.toDouble() / all.size
        assertTrue("pass rate $rate\n$report", rate >= MIN_RATE)
    }

    private companion object { const val MIN_RATE = 0.77 }
}

package io.github.lackovicj.opensosactv.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logika API musí dávat stejné výsledky jako webová verze (src/api). */
class ApiTest {
    @Test
    fun passwordHashesMatchWeb() {
        // Spočítáno stejným vzorcem v Node (md5 jako ve spark-md5).
        assertEquals("e07bd2306aaec8fb725f344b635620f9", sosacPasswordHash("jožo", "heslo"))
        assertEquals("955db0b81ef1989b4a4dfeae8061a9a6", streamujPasswordHash("heslo"))
    }

    @Test
    fun normalizesMovie() {
        val raw = JSONArray(
            """[{"_id":156,"q":"hd","i":"http://kodi-api.sosac.to/obrazky/300/156.jpg","b":"http://kodi-api.sosac.to/obrazky/960/156.jpg",
            "n":{"cs":["Avatar"]},"d":["cz","en+cztit"],"y":"2009","c":82,"m":78,"a":12,"s":["James Cameron"],"f":["CCH Pounder"],
            "g":["Akční","Sci-Fi"],"p":"Popis","l":"07bf02dd9ab195082377","dl":9660,"r":"30.3.2012","w":null}]""",
        )
        val m = objects(raw).map(::normalizeMovie).single()
        assertEquals(156, m.id)
        assertEquals("Avatar", m.title)
        assertEquals(2009, m.year)
        assertEquals("https://kodi-api.sosac.to/obrazky/300/156.jpg", m.poster)
        assertEquals("07bf02dd9ab195082377", m.streamId)
        assertEquals(82, m.ratings.csfd)
        assertEquals(7.8, m.ratings.imdb!!, 0.001)
        assertEquals(listOf("cz", "en"), m.languages.map { it.audio })
        assertEquals("cz", m.languages[1].subtitles)
        assertNull(m.watch.position)
        assertEquals(9660, m.duration)
    }

    @Test
    fun normalizesEpisodeFromList() {
        val raw = JSONObject(
            """{"_id":161605,"i":"http://kodi-api.sosac.to/obrazky/300s/6385.jpg","ie":"http://kodi-api.sosac.to/obrazky/defaultniep.jpg",
            "n":{"cs":"Špionky!","sk":"Špiónky"},"ne":{"cs":"Les Robots attaquent","en":"Man or Machine"},"l":"60a3","dl":1297,"id":6385,"s":1,"ep":24,"w":0}""",
        )
        val e = normalizeEpisode(raw)
        assertEquals("Špionky!", e.serialTitle)
        assertEquals("Les Robots attaquent", e.episodeTitle)
        assertEquals("Špionky! S01E24", e.title)
        assertEquals(6385, e.serialId)
        assertNull("výchozí placeholder se nezobrazuje", e.thumbnail)
        assertEquals(0, e.watch.position)
    }

    @Test
    fun serialDetailSortsSeasonsAndEpisodes() {
        val raw = JSONObject("""{"2":{"1":{"_id":21,"n":{"cs":"B"}}},"1":{"2":{"_id":12,"n":{"cs":"Y"}},"1":{"_id":11,"n":{"cs":"X"},"w":100,"dl":100}}}""")
        val d = normalizeSerialDetail(5, raw, "Seriál")
        assertEquals(listOf(1, 2), d.seasons.map { it.number })
        assertEquals(listOf(11, 12, 21), d.allEpisodes.map { it.id })
        assertEquals("Seriál S01E01", d.allEpisodes[0].title)
        assertEquals(12, findContinueEpisode(d)?.id)
        assertEquals(21, findNextEpisode(d, d.allEpisodes[1])?.id)
    }

    @Test
    fun picksVariantByLanguageThenQuality() {
        val v = listOf(
            StreamVariant("EN", "FHD", "a"),
            StreamVariant("CZ", "HD", "b"),
            StreamVariant("CZ", "UHD", "c"),
        )
        assertEquals("b", pickVariant(v, listOf("CZ", "SK", "EN"), "FHD")?.resolveUrl)
        assertEquals("c", pickVariant(v, listOf("CZ"), "UHD")?.resolveUrl)
        assertEquals("a", pickVariant(v, listOf("EN", "CZ"), "FHD")?.resolveUrl)
    }

    @Test
    fun parsesStreamOptions() {
        val raw = JSONObject("""{"result":1,"errormessage":"Přehraje se pouze část videa.","URL":{"CZ":{"HD":"https://x/1","subtitles":{"CZ titulky":"https://x/s.srt"}},"EN":{"FHD":"https://x/2"}}}""")
        val o = parseStreamOptions(raw)
        assertEquals(2, o.variants.size)
        assertEquals("CZ titulky", o.subtitles.single().label)
        assertEquals("Přehraje se pouze část videa.", o.warning)
        val en = o.variants.first { it.language == "EN" }
        assertEquals("CZ titulky", pickSubtitle(o, en, "CZ")?.label)
        assertNull(pickSubtitle(o, o.variants.first { it.language == "CZ" }, "CZ"))
    }

    @Test
    fun resumeAndProgressRules() {
        val m = MediaItem(1, Kind.Movie, "x", duration = 1000, watch = Watch(500, 1000))
        assertEquals(500, resumePosition(m))
        assertEquals(0, resumePosition(m.copy(watch = Watch(960, 1000))))
        assertEquals(0, resumePosition(m.copy(watch = Watch(5, 1000))))
        assertEquals(1000, normalizePosition(950, 1000))
        assertEquals(300, normalizePosition(300, 1000))
        assertTrue(Watch(900, 1000).finished)
        assertFalse(Watch(700, 1000).finished)
    }

    @Test
    fun decodesWindows1250Subtitles() {
        val bytes = "Příliš žluťoučký".toByteArray(charset("windows-1250"))
        assertEquals("Příliš žluťoučký", decodeSubtitles(bytes))
        assertEquals("Ahoj ď", decodeSubtitles("﻿Ahoj ď".toByteArray()))
    }

    @Test
    fun settingsRejectBadHostnames() {
        val s = parseSettings(JSONObject("""{"domain":"evil.com/x?","streaming_provider":"www.streamuj.tv","current_topic":"Christmas|Vánoční filmy"}"""))
        assertEquals(DEFAULT_SOSAC_DOMAIN, s.sosacDomain)
        assertEquals("Vánoční filmy", s.currentTopic)
    }

    @Test
    fun subtitleLanguages() {
        assertEquals("CZ", subtitleCode("CZ"))
        assertEquals("CZ", subtitleCode("CZ titulky"))
        assertEquals("EN", subtitleCode("English"))
        assertEquals("EN", subtitleCode("eng"))
        assertEquals("SK", subtitleCode("Slovenské"))
        assertEquals("PL", subtitleCode("pl"))
        val o = StreamOptions(
            listOf(StreamVariant("EN", "HD", "u"), StreamVariant("SK", "HD", "u2")),
            listOf(SubtitleTrack("EN", "EN", "s-en"), SubtitleTrack("EN", "SK", "s-sk")),
            null,
        )
        val en = o.variants[0]
        assertNull(pickSubtitle(o, en, "EN"))
        assertEquals("s-sk", pickSubtitle(o, en, "SK")?.url)
        // CZ chybí → slovenské.
        assertEquals("s-sk", pickSubtitle(o, en, "CZ")?.url)
        // Zvuk SK a chci CZ: slovenštině rozumím, titulky ne.
        assertNull(pickSubtitle(o, o.variants[1], "CZ"))
    }

    @Test
    fun parsesSrtAndVtt() {
        val srt = "\uFEFF1\r\n00:00:12,346 --> 00:00:15,098\r\n{\\an8}<i>Ahoj</i>\r\nsvete\r\n\r\n2\r\n00:00:15,500 --> 00:00:17,000\r\nDruhy\r\n"
        val cues = parseSubtitles(srt)
        assertEquals(2, cues.size)
        assertEquals(SubCue(12_346, 15_098, "<i>Ahoj</i>\nsvete"), cues[0])
        assertEquals(listOf(cues[0]), activeCues(cues, 13_000))
        assertTrue(activeCues(cues, 15_200).isEmpty())
        assertEquals(listOf(cues[1]), activeCues(cues, 15_500))
        val vtt = parseSubtitles("WEBVTT\n\n01:02.5 --> 01:04.250 line:0\nText\n")
        assertEquals(SubCue(62_500, 64_250, "Text"), vtt.single())
    }
}

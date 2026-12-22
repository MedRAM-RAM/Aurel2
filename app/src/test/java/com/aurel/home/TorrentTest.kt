package com.aurel.home

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import org.junit.Test

class TorrentTest {
    private val episode = TorrentFile("/media/Downloads/Shows/S01E01.mkv", 100, true, true)
    private val torrent = Torrent("qbittorrent", "hash", "hash", "Show", 1.0, "stalledUP", 100, 0, 0, listOf(episode), true)

    @Test fun pausedQueuedAndCheckingDownloadsAreNotStalled() {
        for (s in listOf("paused", "pausedDL", "stoppedDL", "waiting", "queuedDL", "checkingDL", "moving"))
            assertTrue(s, torrent.copy(state = s, files = listOf(episode.copy(done = false))).stallExempt)
        assertFalse(torrent.copy(state = "stalledDL", files = listOf(episode.copy(done = false))).stallExempt)
    }

    @Test fun keepUnfiledOrDeselectedPartsOfPacks() {
        val other = episode.copy(path = "other.mkv")
        val pack = torrent.copy(files = listOf(episode, other))
        val filed = setOf(episode.path)
        assertFalse(pack.safeToDelete(filed))
        assertFalse(pack.copy(files = listOf(episode, other.copy(selected = false))).safeToDelete(filed))
        assertTrue(pack.safeToDelete(filed + other.path))
    }

    @Test fun episodeMagnetGetsMetadataBeforeTheClientChoosesFiles() {
        val calls = CopyOnWriteArrayList<Pair<String, String>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { http ->
            calls.add(http.requestURI.path to http.requestBody.bufferedReader().use { it.readText() })
            http.sendResponseHeaders(200, 0)
            http.responseBody.use { it.write("Ok.".toByteArray()) }
        }
        server.start()
        try {
            val client = QBittorrent("http://127.0.0.1:" + server.address.port)
            val hash = "a".repeat(40)
            client.add("magnet:?xt=urn:btih:$hash", hash, 1)
            val add = calls.single { it.first == "/torrents/add" }.second
            assertTrue(add.contains("stopped=false"))
            assertTrue(add.contains("stopCondition=MetadataReceived"))
            val pack = torrent.copy(files = listOf(episode, episode.copy(path = "second.mkv")))
            calls.clear()
            assertFalse(client.selectOnly(pack, 8))
            assertTrue(calls.isEmpty())
            assertTrue(client.selectOnly(pack, 1))
            assertEquals(listOf("/torrents/filePrio", "/torrents/filePrio", "/torrents/start"), calls.map { it.first })
            assertTrue(calls[0].second.contains("id=0&priority=0"))
            assertTrue(calls[1].second.contains("id=1&priority=1"))
        } finally { server.stop(0) }
    }

    @Test fun emptySelectionIsNotACompletedDownload() {
        assertFalse(torrent.copy(files = listOf(episode.copy(selected = false))).complete)
        assertTrue(torrent.complete)
    }

    @Test fun invalidAndTransientStatesDoNotCountAsReady() {
        for (s in listOf("missingFiles", "error", "checkingUP", "checkingResumeData", "moving", "removed"))
            assertFalse(s, torrent.copy(state = s).complete)
    }
}

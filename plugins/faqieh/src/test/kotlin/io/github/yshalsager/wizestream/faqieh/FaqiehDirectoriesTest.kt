/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class FaqiehDirectoriesTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var preferences: MemoryPreferences
    private lateinit var service: FaqiehService
    @Before fun setup() {
        downloader = FixtureDownloader()
        preferences = MemoryPreferences()
        NewPipe.init(downloader)
        service = FaqiehService(12345, preferences)
    }

    @Test fun `public and synthetic directory URLs are channel links with local strict handlers`() {
        for (kind in FaqiehUrls.directories) {
            for (url in listOf("https://faqieh.com/ar/$kind", "https://www.faqieh.com/en/$kind?mode=video", "faqieh://browse/$kind?mode=audio")) {
                assertTrue(url, service.channelLHFactory.acceptUrl(url))
                assertFalse(service.streamLHFactory.acceptUrl(url))
                assertFalse(service.playlistLHFactory.acceptUrl(url))
                val handler = service.channelLHFactory.fromUrl(url)
                val directory = FaqiehUrls.directoryKey(handler.id)!!
                assertEquals(kind, directory.kind)
                assertEquals(handler.id, service.channelLHFactory.fromUrl(handler.url).id)
                assertEquals(handler.url, service.channelLHFactory.fromId(handler.id).url)
                val tab = service.channelTabLHFactory.fromUrl(handler.url)
                assertEquals(directory.tab, tab.contentFilters.single().name)
                assertTrue(tab.url.endsWith("#${directory.tab}"))
            }
        }
        val invalid = listOf("https://faqieh.com.evil/ar/speakers", "https://faqieh.com@evil/ar/channels", "file:///ar/playlists",
            "https://faqieh.com:8080/ar/speakers", "https://faqieh.com/ar/%73peakers", "faqieh://browse/media",
            "faqieh://browse/speakers/extra", "https://faqieh.com/ar/speakers?t=0", "https://faqieh.com/ar/speakers?mode=bad",
            "https://faqieh.com/ar/channels?mode=audio&mode=video", "https://faqieh.com/ar/playlists#channels", "https://faqieh.com/ar/speakers#tracks")
        for (url in invalid) { assertNull(url, FaqiehUrls.directory(url)); assertFalse(url, service.channelLHFactory.acceptUrl(url)) }
        assertNull(FaqiehUrls.directory("https://faqieh.com/ar/speakers/10"))
        assertTrue(service.channelLHFactory.acceptUrl("https://faqieh.com/ar/speakers/10"))
        assertThrows(ParsingException::class.java) { service.channelLHFactory.fromId("browse/media/audio") }
        assertThrows(ParsingException::class.java) { service.channelTabLHFactory.fromQuery("browse/speakers/audio", listOf(FilterItem(-1, "tracks")), emptyList()) }
        assertTrue(downloader.requests.isEmpty())
    }

    @Test fun `directory metadata uses real channel tab contracts without pretending to be a speaker`() {
        for (kind in FaqiehUrls.directories) {
            val directory = FaqiehUrls.Directory(kind)
            val info = ChannelInfo.getInfo(service, directory.url)
            assertEquals(directory.name, info.name)
            assertEquals(service.serviceId, info.serviceId)
            assertEquals(directory.key, info.id)
            assertEquals(-1L, info.subscriberCount)
            assertEquals(directory.tab, info.tabs.single().contentFilters.single().name)
            assertTrue(info.relatedItems.isEmpty())
            assertTrue(info.errors.toString(), info.errors.isEmpty())
        }
        assertTrue(downloader.requests.isEmpty())
    }

    @Test fun `directory tabs return paginated correctly typed entities with no per row metadata fanout`() {
        downloader.paginateDirectories = true
        for (kind in FaqiehUrls.directories) {
            val root = service.getChannelExtractor(FaqiehUrls.Directory(kind).url).apply { fetchPage() }
            val tab = service.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }
            val first = tab.initialPage.items.single()
            assertEquals(service.serviceId, first.serviceId)
            assertEquals(kind, FaqiehUrls.ref(first.url)!!.kind)
            if (kind == "playlists") assertTrue(first is PlaylistInfoItem) else assertTrue(first is ChannelInfoItem)
            val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(tab.initialPage.nextPage) } }.toByteArray()
            val page = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as Page }
            val second = tab.getPage(page)
            assertEquals(1, second.items.size)
            assertNotEquals(first.url, second.items.single().url)
            assertNull(second.nextPage)
        }
        assertEquals(6, downloader.requests.size)
        assertTrue(downloader.requests.none { Regex("/(speakers|channels|playlists)/[0-9]+").containsMatchIn(it) })
    }

    @Test fun `selecting directory rows opens existing speaker channel or playlist extractors`() {
        for (kind in FaqiehUrls.directories) {
            val root = service.getChannelExtractor(FaqiehUrls.Directory(kind).url).apply { fetchPage() }
            val item = service.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }.initialPage.items.single()
            if (kind == "playlists") {
                val playlist = service.getPlaylistExtractor(item.url).apply { fetchPage() }
                assertFalse(playlist.initialPage.items.isEmpty())
            } else {
                val channel = service.getChannelExtractor(item.url).apply { fetchPage() }
                assertEquals(setOf("tracks", "videos", "playlists"), channel.tabs.map { it.contentFilters.single().name }.toSet())
                assertFalse(channel.initialPage.items.isEmpty())
            }
        }
    }

    @Test fun `directory modes survive saved metadata and cannot consume another directory continuation`() {
        preferences.putBoolean("prefer_video", true)
        val info = ChannelInfo.getInfo(service, "https://faqieh.com/ar/speakers")
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(info) } }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as ChannelInfo }
        preferences.putBoolean("prefer_video", false)
        downloader.paginateDirectories = true
        val tab = service.getChannelTabExtractor(restored.tabs.single()).apply { fetchPage() }
        assertTrue(FaqiehUrls.ref(tab.initialPage.items.single().url)!!.video)
        assertTrue(FaqiehUrls.ref(tab.getPage(tab.initialPage.nextPage).items.single().url)!!.video)
        val other = service.getChannelExtractor("https://faqieh.com/ar/channels").apply { fetchPage() }
        val otherTab = service.getChannelTabExtractor(other.tabs.single()).apply { fetchPage() }
        val before = downloader.requests.size
        assertThrows(ParsingException::class.java) { otherTab.getPage(tab.initialPage.nextPage) }
        assertEquals(before, downloader.requests.size)
    }

    @Test fun `entity searches expose Browse navigation once without changing results or captured mode`() {
        downloader.paginateDirectories = true
        for ((index, kind) in FaqiehUrls.directories.withIndex()) {
            preferences.putBoolean("prefer_video", true)
            val search = service.getSearchExtractor(service.searchQHFactory.fromQuery("الصلاة", listOf(FilterItem(index + 2, "test")), emptyList()))
            preferences.putBoolean("prefer_video", false)
            search.fetchPage()
            val first = search.initialPage
            assertEquals(2, first.items.size)
            assertTrue(first.items.first() is ChannelInfoItem)
            val browse = FaqiehUrls.directory(first.items.first().url)!!
            assertEquals(kind, browse.kind)
            assertTrue(browse.video)
            assertEquals(kind, FaqiehUrls.ref(first.items.last().url)!!.kind)
            assertTrue(FaqiehUrls.ref(first.items.last().url)!!.video)
            val second = search.getPage(first.nextPage)
            assertEquals(1, second.items.size)
            assertNull(FaqiehUrls.directory(second.items.single().url))
        }
        assertEquals(6, downloader.requests.size)
    }

    @Test fun `cached audio exposes directory navigation as channel cards not recording cards`() {
        val info = StreamInfo.getInfo(service.getStreamExtractor("faqieh://media/1?mode=audio&t=42"))
        val directories = info.relatedItems.filterIsInstance<ChannelInfoItem>()
        assertEquals(3, directories.size)
        assertEquals(FaqiehUrls.directories.toSet(), directories.map { FaqiehUrls.directory(it.url)!!.kind }.toSet())
        for (item in directories) {
            assertEquals(service.serviceId, item.serviceId)
            assertEquals(-1L, item.streamCount)
            assertTrue(service.channelLHFactory.acceptUrl(item.url))
            assertFalse(service.streamLHFactory.acceptUrl(item.url))
        }
        assertEquals(NewPipe.getService("YouTube").serviceId, info.relatedItems.filterIsInstance<StreamInfoItem>().single().serviceId)
        assertEquals(1, downloader.requests.size)
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.search.filter.FilterItem

internal fun FaqiehService.directoryItems(video: Boolean = preferVideo): List<ChannelInfoItem> = FaqiehUrls.directories.map { kind ->
    val directory = FaqiehUrls.Directory(kind, video)
    ChannelInfoItem(serviceId, directory.url, "Browse $kind").apply {
        thumbnailUrl = FaqiehUrls.ICON
        description = "Browse all Faqieh $kind. Follow this directory to add it as a channel home tab."
        streamCount = -1
        subscriberCount = -1
    }
}

/** A pinnable directory, not a real speaker/channel or a recording-only kiosk. */
class FaqiehDirectoryExtractor(private val provider: FaqiehService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private val directory = FaqiehUrls.directoryKey(handler.id) ?: throw ParsingException("Invalid Faqieh directory")
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = directory.name
    override fun getAvatarUrl() = FaqiehUrls.ICON
    override fun getDescription() = "Browse Faqieh ${directory.kind}. Follow this directory, then select it in the host's channel home-tab settings."
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = listOf(provider.channelTabLHFactory.fromQuery(directory.key, listOf(FilterItem(-1, directory.tab)), emptyList()))
}

class FaqiehDirectoryTabExtractor(private val provider: FaqiehService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private val directory = FaqiehUrls.directoryKey(handler.id) ?: throw ParsingException("Invalid Faqieh directory tab")
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        if (tab != directory.tab) throw ParsingException("Unsupported Faqieh directory tab")
        return provider.collection("/${directory.kind}", emptyMap(), downloader, url, page) {
            provider.entityItem(it, directory.kind, directory.video)
        }
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return load(page, downloader) }
}

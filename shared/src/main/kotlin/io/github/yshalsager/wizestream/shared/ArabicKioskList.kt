/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shared

import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.kiosk.KioskList
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem

/** Arabic picker labels without changing registered feed IDs, URLs or older saved tabs. */
open class ArabicKioskList(service: StreamingService, private val labels: Map<String, String>) : KioskList(service) {
    private val ids = labels.entries.associate { it.value to it.key }
    override fun getAvailableKiosks(): Set<String> = super.getAvailableKiosks().map { labels[it] ?: it }.toSet()
    override fun getDefaultKioskId(): String? = super.getDefaultKioskId()?.let { labels[it] ?: it }
    override fun getExtractorById(id: String, page: Page?, localization: Localization?): KioskExtractor<*> =
        super.getExtractorById(ids[id] ?: id, page, localization)
    override fun getListLinkHandlerFactoryByType(type: String): ListLinkHandlerFactory {
        val original = super.getListLinkHandlerFactoryByType(ids[type] ?: type)
        return object : ListLinkHandlerFactory() {
            override fun onAcceptUrl(url: String) = original.acceptUrl(url)
            override fun getId(url: String) = original.getId(url).let { labels[it] ?: it }
            override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                original.getUrl(ids[id] ?: id, contentFilter, sortFilter)
        }
    }
}

/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shared

import com.grack.nanojson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext

/** Runs in each provider's test runtime against that provider's actual manifest and factories. */
class ArabicEntriesTest {
    @Test fun `Arabic picker labels preserve old IDs URLs filters and factory round trips`() {
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = error("Picker must not perform network I/O")
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Picker must not perform network I/O")
        })
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val prefs = object : PluginPreferences {
            private val values = mutableMapOf<String, String>()
            override fun getString(key: String) = values[key]
            override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
            override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
            override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
            override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
        }
        val plugin = Class.forName(manifest.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val service = plugin.createService(54321, object : WizeStreamPluginContext {
            override fun getPluginId() = manifest.getString("pluginId")
            override fun getPreferences() = prefs
            override fun getProfileId() = "arabic-label-test"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        })
        val kiosks = service.kioskList
        val latin = Regex("[A-Za-z]")
        assertTrue(kiosks.availableKiosks.isNotEmpty())
        assertTrue(kiosks.defaultKioskId in kiosks.availableKiosks)
        for (label in kiosks.availableKiosks) {
            assertFalse(label, latin.containsMatchIn(label))
            val extractor = kiosks.getExtractorById(label, null)
            assertFalse(extractor.name, latin.containsMatchIn(extractor.name))
            val legacy = kiosks.getExtractorById(extractor.id, null)
            assertEquals(extractor.url, legacy.url)
            val factory = kiosks.getListLinkHandlerFactoryByType(label)
            assertEquals(extractor.url, factory.fromId(label).url)
            assertEquals(label, factory.fromUrl(extractor.url).id)
            assertEquals(extractor.url, kiosks.getExtractorByUrl(extractor.url, null).url)
        }
        for (group in service.searchQHFactory.availableContentFilter.filterGroups) {
            assertFalse(group.groupName, latin.containsMatchIn(group.groupName))
            for (item in group.filterItems) assertFalse(item.name, latin.containsMatchIn(item.name))
        }
        for (group in service.searchQHFactory.availableSortFilter?.filterGroups.orEmpty()) {
            assertFalse(group.groupName, latin.containsMatchIn(group.groupName))
            group.filterItems.firstOrNull()?.let { assertFalse(it.name, latin.containsMatchIn(it.name)) }
        }
        assertEquals(114, ARABIC_SURAHS.size)
        assertEquals("سورة الفاتحة", surahName(1)); assertEquals("سورة الناس", surahName(114))
    }
}

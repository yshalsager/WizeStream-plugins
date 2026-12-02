/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.*

class KalelmStreamExtractor(private val provider: KalelmService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private var resolved = handler.id
    private lateinit var post: Post
    override fun onFetchPage(downloader: Downloader) {
        post = if (resolved.startsWith("file/")) {
            val audio = KalelmUrls.url(resolved)
            Post(resolved, "ملف صوتي — " + KalelmUrls.decode(audio.substringAfterLast('/').substringBeforeLast('.').replace("+", "%2B")), audio, "", "", null)
        } else provider.api.detail(resolved, downloader)
        resolved = post.key
    }
    override fun getId() = resolved
    override fun getUrl() = KalelmUrls.url(resolved)
    override fun getOriginalUrl() = url
    override fun getName() = post.title
    override fun getUploaderName() = post.uploader()
    override fun getUploaderUrl() = post.uploaderUrl()
    override fun getThumbnailUrl() = ""
    override fun getLength() = -1L
    override fun getViewCount() = -1L
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getDescription() = Description(listOf(post.title, post.description, if (id.startsWith("content/archive/")) "من أرشيف دروس الإمارات؛ المحتوى الجديد على كنوز العلم." else "", "المصدر: ${post.audio}").filter(String::isNotBlank).joinToString("\n\n"), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId(id).setContent(post.audio, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams() = emptyList<VideoStream>()
    override fun getVideoOnlyStreams() = emptyList<VideoStream>()
    override fun getRelatedItems(): MultiInfoItemsCollector = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOf(provider.channelItem("root", "تصفح الأقسام والمشايخ والسلاسل")))
        if (id.startsWith("content/")) {
            val section = id.split('/').drop(1).take(2).joinToString("/")
            addAll(listOf(provider.channelItem("section/$section", sectionName(section))))
        }
    }
}

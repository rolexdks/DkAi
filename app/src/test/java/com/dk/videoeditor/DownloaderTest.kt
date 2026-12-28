package com.dk.videoeditor

import com.dk.videoeditor.downloader.MediaParser
import org.junit.Assert.*
import org.junit.Test

class DownloaderTest {
    private val yt = """
    {"id":"abc","title":"Test video","uploader":"DK","extractor_key":"Youtube","duration":60,
     "thumbnail":"https://i.ytimg.com/vi/abc/hq.jpg","webpage_url":"https://www.youtube.com/watch?v=abc",
     "formats":[
      {"format_id":"sb0","ext":"mhtml","protocol":"mhtml","vcodec":"none","acodec":"none","format_note":"storyboard"},
      {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","abr":129.5,"filesize":970000},
      {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","abr":135.0,"filesize":1000000},
      {"format_id":"18","ext":"mp4","vcodec":"avc1.42001E","acodec":"mp4a.40.2","width":640,"height":360,"tbr":500,"filesize":3700000},
      {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","width":1920,"height":1080,"fps":30,"tbr":4000,"filesize":30000000},
      {"format_id":"248","ext":"webm","vcodec":"vp9","acodec":"none","width":1920,"height":1080,"fps":30,"tbr":2600,"filesize":19500000},
      {"format_id":"313","ext":"webm","vcodec":"vp9","acodec":"none","width":3840,"height":2160,"fps":30,"tbr":18000,"filesize":135000000}
     ]}
    """.trimIndent()

    @Test fun parsesAndOffersEveryQuality() {
        val info = MediaParser.parse("WARNING: something\n$yt", "https://youtu.be/abc")
        assertEquals("Test video", info.title)
        assertTrue(info.formats.isNotEmpty())
        val c = MediaParser.choices(info, 34)
        val labels = c.joinToString { it.label }
        assertTrue(labels, c.any { it.label.contains("4K") && !it.audioOnly })
        assertTrue(labels, c.any { it.label.contains("1080p") && !it.audioOnly })
        assertTrue(labels, c.any { it.label.contains("360p") && !it.audioOnly })
        assertTrue(labels, c.any { it.audioOnly })
        // 1080p with H.264 is merged with AAC into an MP4 that every phone / editor can open
        val hd = c.first { it.label.contains("1080p") && !it.audioOnly }
        assertEquals("mp4", hd.ext)
        assertEquals(listOf("137", "140"), hd.parts)
        assertFalse(hd.convert)
        // 4K on YouTube is VP9 only -> converted to an H.264 MP4 with sound (gallery + Instagram)
        val uhd = c.first { it.label.contains("4K") }
        assertEquals("mp4", uhd.ext)
        assertTrue(uhd.convert)
        assertEquals(2, uhd.parts.size)
        // no WebM video is ever offered
        assertFalse(c.any { !it.audioOnly && it.ext == "webm" })
        // no storyboard formats
        assertFalse(c.any { it.parts.contains("sb0") })
    }

    @Test fun findsLinkInSharedText() {
        assertEquals("https://www.instagram.com/reel/XYZ/?igsh=1", MediaParser.findUrl("Check this https://www.instagram.com/reel/XYZ/?igsh=1"))
        assertEquals("https://youtu.be/abc", MediaParser.findUrl("Watch (https://youtu.be/abc)."))
        assertNull(MediaParser.findUrl("no link here"))
        assertTrue(MediaParser.isVideoSite("https://fb.watch/xyz/"))
        assertTrue(MediaParser.isVideoSite("https://m.youtube.com/shorts/abc"))
        assertFalse(MediaParser.isVideoSite("https://example.com/a"))
    }

    @Test fun qualityNames() {
        assertEquals("4K", MediaParser.qualityName(2160))
        assertEquals("1080p", MediaParser.qualityName(1080))
        assertEquals("720p", MediaParser.qualityName(720))
    }

    @Test fun browserSnifferFindsVideosAndSkipsPieces() {

        val B = com.dk.videoeditor.downloader.BrowserActivity
        assertEquals(com.dk.videoeditor.downloader.FoundMedia.Kind.FILE, B.classify("https://cdn.x.com/v/a.mp4?token=1", null))
        assertEquals(com.dk.videoeditor.downloader.FoundMedia.Kind.HLS, B.classify("https://cdn.x.com/master.m3u8", null))
        assertEquals(com.dk.videoeditor.downloader.FoundMedia.Kind.DASH, B.classify("https://cdn.x.com/manifest.mpd", null))
        assertNull(B.classify("https://cdn.x.com/seg001.ts", null))
        assertNull(B.classify("https://cdn.x.com/logo.png", null))
        assertEquals(B.dedupeKey("https://a.com/v.mp4?x=1"), B.dedupeKey("https://a.com/v.mp4?x=1&range=0-1000"))
    }

    @Test fun instagramRestrictedAsksForLogin() {
        val err = "ERROR: [Instagram] DhUUtttyCYT: This content isn't available to everyone: It can't be seen by certain audiences."
        val msg = com.dk.videoeditor.downloader.YtDlp.friendlyError(err)
        assertTrue(msg, msg.startsWith(com.dk.videoeditor.downloader.SiteLogin.NEEDS_LOGIN))
        assertFalse(msg, msg.contains("[Instagram]"))
        assertEquals("Instagram", com.dk.videoeditor.downloader.SiteLogin.siteFor("https://www.instagram.com/reel/DhUUtttyCYT/")?.name)
        assertEquals("TeraBox", com.dk.videoeditor.downloader.SiteLogin.siteFor("https://1024terabox.com/s/1abc")?.name)
        assertEquals("यह लिंक सीधे सपोर्टेड नहीं है", com.dk.videoeditor.downloader.YtDlp.friendlyError("ERROR: Unsupported URL: https://x.y"))
    }

    @Test fun youTubeIds() {
        assertEquals("dQw4w9WgXcQ", com.dk.videoeditor.downloader.youTubeId("https://youtu.be/dQw4w9WgXcQ?si=1"))
        assertEquals("dQw4w9WgXcQ", com.dk.videoeditor.downloader.youTubeId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertTrue(com.dk.videoeditor.downloader.isYouTube("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test fun diskWalaOpensInItsApp() {
        val A = com.dk.videoeditor.downloader.AppOnly
        assertEquals("com.diskwalaapp", A.of("https://www.diskwala.com/app/6b2e8cded1b63d653e3c53a1")?.pkg)
        assertNull(A.of("https://www.instagram.com/reel/abc/"))
        assertNull(A.of("not a link"))
    }

    @Test fun adBlockerBlocksAdsNotVideos() {
        val A = com.dk.videoeditor.downloader.AdBlock
        val list = java.io.File("src/main/assets/adblock_hosts.txt").readLines().mapNotNull { A.parse(it) }.toSet()
        assertTrue(list.size > 5000)
        assertTrue(A.isAd("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", list))
        assertTrue(A.isAd("https://securepubads.g.doubleclick.net/tag/js/gpt.js", list))
        assertTrue(A.isAd("https://www.popads.net/pop.js", list))
        assertTrue(A.isAd("https://cdn.example.com/ads/vast.xml", list))
        assertFalse(A.isAd("https://rr3---sn-a5m7.googlevideo.com/videoplayback?mime=video%2Fmp4", list))
        assertFalse(A.isAd("https://scontent.cdninstagram.com/v/t50/video.mp4", list))
        assertFalse(A.isAd("https://www.terabox.com/sharing/link?surl=abc", list))
        assertFalse(A.isAd("https://www.youtube.com/watch?v=dQw4w9WgXcQ", list))
        assertFalse(A.isAd("https://www.google.com/search?q=dk", list))
        assertEquals("example.com", A.site("www.m.example.com"))
        assertEquals("127.0.0.1 ads.x.com".let { A.parse(it) }, "ads.x.com")
    }

    @Test fun fullFileUrlDropsByteRange() {
        val D = com.dk.videoeditor.downloader.Downloads
        assertEquals("https://scontent.cdninstagram.com/v/a.mp4?efg=x&oh=1",
            D.fullFileUrl("https://scontent.cdninstagram.com/v/a.mp4?efg=x&bytestart=0&byteend=9999&oh=1"))
        assertEquals("https://video.fbcdn.net/v.mp4", D.fullFileUrl("https://video.fbcdn.net/v.mp4?bytestart=10&byteend=20"))
        assertEquals("https://a.com/v.mp4", D.fullFileUrl("https://a.com/v.mp4"))
    }
}

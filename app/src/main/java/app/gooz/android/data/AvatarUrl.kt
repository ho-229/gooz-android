package app.gooz.android.data

import java.net.URI

/** Optional media never makes an otherwise valid old export unusable. */
object AvatarUrl {
    fun accepted(value: String?, platform: Platform): String? = value?.takeIf { text ->
        text.length <= 2048 && runCatching {
            val uri = URI(text)
            uri.scheme == "https" && uri.userInfo == null && uri.port == -1 && uri.fragment == null &&
                when (platform) {
                    Platform.X -> uri.host == "pbs.twimg.com" && uri.path.startsWith("/profile_images/")
                    Platform.PIXIV -> uri.host == "i.pximg.net"
                }
        }.getOrDefault(false)
    }
}

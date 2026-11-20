package app.gooz.android

import app.gooz.android.data.Account
import app.gooz.android.data.Platform
import java.time.Instant

fun account(
    id: String? = "9007199254740993",
    handle: String? = "artist",
    bio: String? = "C105 参加 東A-01a",
    platform: Platform = Platform.X,
    time: String = "2026-11-04T00:00:00Z",
) = Account(platform, id, if (platform == Platform.PIXIV) null else handle, "画师", bio,
    Instant.parse("2026-01-01T00:00:00Z"), Instant.parse(time), setOf("api"))

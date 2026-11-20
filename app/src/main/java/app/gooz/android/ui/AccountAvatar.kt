package app.gooz.android.ui

import app.gooz.android.R
import app.gooz.android.i18n.*
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.gooz.android.data.Account
import app.gooz.android.data.AvatarUrl
import app.gooz.android.data.Platform
import coil3.compose.AsyncImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest

/** One shared asynchronous, size-aware image loader with memory/disk caching. */
@Composable
internal fun AccountAvatar(account: Account, onOpen: (() -> Unit)? = null, imageLoader: ImageLoader? = null) {
    val strings = rememberStrings()
    val context = LocalContext.current
    val request = remember(context, account.avatarUrl, account.platform) {
        accountAvatarRequest(context, account)
    }
    Box(Modifier.size(48.dp).testTag("account-avatar-${account.key}")
        .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)
        .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = strings[R.string.text_open_profile_232, account.platform.label, account.title] }), contentAlignment = Alignment.Center) {
        // Remains visible for missing/failed images without a spinner or row resizing.
        Text(remember(account.title) { account.title.trim().removePrefix("@").let { if (it.isEmpty()) "?" else String(Character.toChars(it.codePointAt(0))) } },
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (request != null) AsyncImage(model = request, imageLoader = imageLoader ?: SingletonImageLoader.get(context), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

internal fun accountAvatarRequest(context: Context, account: Account): ImageRequest? =
    AvatarUrl.accepted(account.avatarUrl, account.platform)?.let { url ->
        ImageRequest.Builder(context).data(url).apply {
            if (account.platform == Platform.PIXIV) httpHeaders(NetworkHeaders.Builder().set("Referer", "https://www.pixiv.net/").build())
        }.build()
    }

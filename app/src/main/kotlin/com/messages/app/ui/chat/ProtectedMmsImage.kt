package com.messages.app.ui.chat

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.messages.app.R
import com.messages.core.media.MediaRef
import com.messages.core.secret.LockedMmsMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keep decrypted bundle images out of Coil's disk and memory caches. */
@Composable
internal fun ProtectedMmsImage(mediaRef: String, space: String) {
    val context = LocalContext.current
    var data by remember(mediaRef, space) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(mediaRef, space) { mutableStateOf(false) }
    LaunchedEffect(mediaRef, space) {
        val part = withContext(Dispatchers.IO) {
            MediaRef.asFile(mediaRef)?.let {
                when {
                    LockedMmsMedia.isProtected(it) -> LockedMmsMedia.readPrimary(context, it)
                    com.messages.core.secret.LockedPduMedia.isProtected(it) -> com.messages.core.secret.LockedPduMedia.readPrimary(context, it)
                    space != com.messages.core.db.Spaces.LOCKED && com.messages.core.media.PlainMmsMedia.isBundle(it) ->
                        com.messages.core.media.PlainMmsMedia.readPrimary(it)
                    space != com.messages.core.db.Spaces.LOCKED && com.messages.core.media.PlainPduMedia.isPdu(it) ->
                        com.messages.core.media.PlainPduMedia.readPrimary(it)
                    else -> null
                }
            }
        }
        if (part == null || !part.mimeType.startsWith("image/")) {
            part?.data?.fill(0)
            failed = true
        } else data = part.data
    }
    DisposableEffect(mediaRef, space) { onDispose { data?.fill(0); data = null } }
    if (failed) {
        Text(stringResource(R.string.voice_message_unavailable), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(14.dp))
    } else {
        AsyncImage(
            model = ImageRequest.Builder(context).data(data)
                .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build(),
            contentDescription = stringResource(R.string.chat_mms_image),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
        )
    }
}

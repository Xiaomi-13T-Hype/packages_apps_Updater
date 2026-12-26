/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.lineageos.updater.deviceinfo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.debug.UiModePreviews
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.lineageos.updater.R
import org.lineageos.updater.ui.UpdaterEmblem
import org.lineageos.updater.ui.UpdaterTheme

private const val WALLPAPER_SCRIM_ALPHA = 0.42f
private const val WALLPAPER_BLUR_DP = 30
private const val PICSUM_WIDTH = 480
private const val PICSUM_HEIGHT = 480
private const val NETWORK_TIMEOUT_MS = 8_000
private const val BITMAP_CACHE_SIZE = 4
private const val WALLPAPER_FADE_IN_MS = 450
private const val WALLPAPER_ROTATE_INTERVAL_MS = 60_000L

private val bitmapCache = LruCache<String, Bitmap>(BITMAP_CACHE_SIZE)

@Composable
fun UpdaterCard(
    buildVersion: String,
    androidVersion: String,
    buildDate: String,
    securityPatch: String,
    modifier: Modifier = Modifier,
    maintainer: String? = null,
    device: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.extraLarge
    var picsumSeed by rememberSaveable { mutableIntStateOf(Random.nextInt(Int.MAX_VALUE)) }
    val wallpaperUrl = "https://picsum.photos/seed/$picsumSeed/$PICSUM_WIDTH/$PICSUM_HEIGHT"

    LaunchedEffect(Unit) {
        while (true) {
            delay(WALLPAPER_ROTATE_INTERVAL_MS)
            picsumSeed = Random.nextInt(Int.MAX_VALUE)
        }
    }

    var displayedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var incomingBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    val crossfadeAlpha = remember { Animatable(0f) }

    LaunchedEffect(wallpaperUrl) {
        val bitmap = bitmapCache.get(wallpaperUrl)?.asImageBitmap()
            ?: fetchWallpaperBitmap(wallpaperUrl)?.also {
                bitmapCache.put(wallpaperUrl, it)
            }?.asImageBitmap()

        bitmap ?: return@LaunchedEffect

        incomingBitmap = bitmap
        crossfadeAlpha.snapTo(0f)
        crossfadeAlpha.animateTo(1f, animationSpec = tween(WALLPAPER_FADE_IN_MS))
        displayedBitmap = bitmap
        incomingBitmap = null
        crossfadeAlpha.snapTo(1f)
    }

    val hasWallpaper = displayedBitmap != null || incomingBitmap != null
    val heroContentColor = if (hasWallpaper) Color.White else colors.onPrimaryContainer

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = cardShape,
            color = colors.primaryContainer,
            contentColor = heroContentColor,
        ) {
            Box(Modifier.fillMaxWidth().clip(cardShape)) {
                displayedBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .blur(radius = WALLPAPER_BLUR_DP.dp),
                    )
                }

                incomingBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = crossfadeAlpha.value }
                            .blur(radius = WALLPAPER_BLUR_DP.dp),
                    )
                }

                if (hasWallpaper) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(alpha = WALLPAPER_SCRIM_ALPHA))
                    )
                }

                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        stringResource(R.string.brand_name),
                        modifier = Modifier.fillMaxWidth().semantics { heading() },
                        style = MaterialTheme.typography.displayMediumEmphasized,
                        color = heroContentColor,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.updater_installed_version),
                                style = MaterialTheme.typography.labelLargeEmphasized,
                                color = heroContentColor.copy(alpha = 0.9f),
                            )
                            Text(
                                buildVersion,
                                style = MaterialTheme.typography.headlineSmallEmphasized,
                                color = heroContentColor,
                            )
                            Text(
                                if (!maintainer.isNullOrBlank())
                                    stringResource(R.string.updater_maintainer_by, maintainer)
                                else stringResource(R.string.updater_build_unofficial),
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                                color = heroContentColor.copy(alpha = 0.9f),
                            )
                        }
                        UpdaterEmblem(
                            Icons.Rounded.SystemUpdate,
                            Modifier.size(56.dp),
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = colors.surface.copy(alpha = if (hasWallpaper) 0.72f else 0.65f),
                        contentColor = colors.onSurface,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp).semantics(
                                mergeDescendants = true
                            ) {},
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, null)
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (!device.isNullOrBlank()) {
                                    Text(device, style = MaterialTheme.typography.titleMediumEmphasized)
                                }
                                Text(
                                    stringResource(R.string.header_android_version, androidVersion),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BuildDetail(
                stringResource(R.string.build_date),
                buildDate,
                Icons.Rounded.CalendarToday,
                Modifier.weight(1f),
            )
            BuildDetail(
                stringResource(R.string.security_update),
                securityPatch,
                Icons.Rounded.Security,
                Modifier.weight(1f),
            )
        }
    }
}

private suspend fun fetchWallpaperBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
    var connection: HttpURLConnection? = null
    try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = NETWORK_TIMEOUT_MS
            readTimeout = NETWORK_TIMEOUT_MS
            instanceFollowRedirects = true
        }
        val bytes = connection.inputStream.use { it.readBytes() }

        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        var sampleSize = 1
        while (boundsOptions.outWidth / (sampleSize * 2) >= PICSUM_WIDTH &&
            boundsOptions.outHeight / (sampleSize * 2) >= PICSUM_HEIGHT
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    } catch (e: IOException) {
        null
    } finally {
        connection?.disconnect()
    }
}

@Composable
private fun BuildDetail(label: String, value: String, icon: ImageVector, modifier: Modifier) {
    Surface(
        modifier.fillMaxHeight(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            Modifier.padding(20.dp).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.titleMediumEmphasized)
        }
    }
}

@UiModePreviews
@Preview(name = "Large text", widthDp = 320, fontScale = 1.5f)
@Composable
private fun UpdaterCardPreview() {
    UpdaterTheme {
        UpdaterCard(
            "3.12",
            "16",
            "Oct 20",
            "Oct 2026",
            maintainer = "GhostRX89",
            device = "Nothing Phone (2)",
        )
    }
}

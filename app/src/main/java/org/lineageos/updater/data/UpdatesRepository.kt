/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.updater.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.lineageos.updater.data.source.local.UpdatesLocalDataSource
import org.lineageos.updater.data.source.network.UpdatesNetworkDataSource
import org.lineageos.updater.data.source.network.toFullUpdate
import org.lineageos.updater.data.source.network.toUpdate
import org.lineageos.updater.deviceinfo.DeviceInfoUtils
import org.lineageos.updater.download.ParallelDownloadClient
import org.lineageos.updater.notifications.NotificationHelper
import org.lineageos.updater.util.NetworkMonitor
import java.io.IOException

private const val TAG = "UpdatesRepository"

class UpdatesRepository(
    private val networkMonitor: NetworkMonitor,
    private val notificationHelper: NotificationHelper,
    private val networkDataSource: UpdatesNetworkDataSource,
    private val localDataSource: UpdatesLocalDataSource,
) {
    private val _deviceMetadata = MutableStateFlow(DeviceMetadata())
    val deviceMetadata: StateFlow<DeviceMetadata> = _deviceMetadata.asStateFlow()

    fun observeLocalUpdates(): Flow<List<Update>> = localDataSource.observeUpdates()

    /**
     * Fetches available updates from the server, syncs the local database, and posts a
     * notification if new updates are found. Callers observe [observeLocalUpdates] for results —
     * Room only emits when the stored data actually changes.
     *
     * @return the timestamp of the fetch, or null if skipped due to no network.
     * @throws IOException on network or HTTP errors.
     * @throws SerializationException if the response cannot be parsed.
     */
    suspend fun fetchUpdates(): Long? {
        if (!networkMonitor.currentNetworkState.isOnline) return null

        val networkUpdatesRaw = withContext(Dispatchers.IO) {
            networkDataSource.fetchUpdates()
        }

        _deviceMetadata.value = DeviceMetadata(
            maintainer = networkUpdatesRaw.firstNotNullOfOrNull {
                it.maintainer?.takeIf(String::isNotBlank)
            },
            device = networkUpdatesRaw.firstNotNullOfOrNull {
                it.device?.takeIf(String::isNotBlank)
            },
            forum = networkUpdatesRaw.firstNotNullOfOrNull {
                it.forum?.takeIf(String::isNotBlank)
            },
            telegram = networkUpdatesRaw.firstNotNullOfOrNull {
                it.telegram?.takeIf(String::isNotBlank)
            } ?: DeviceMetadata.DEFAULT_TELEGRAM,
            paypal = networkUpdatesRaw.firstNotNullOfOrNull {
                it.paypal?.takeIf(String::isNotBlank)
            } ?: DeviceMetadata.DEFAULT_PAYPAL,
        )

        val networkUpdates = networkUpdatesRaw
            .map { it.toUpdate() }
            .filter { filterUpdates(it) && isUpdateReachable(it) }

        val networkIds = networkUpdates.map { it.downloadId }.toSet()

        val localUpdates = withContext(Dispatchers.IO) {
            localDataSource.getUpdates()
        }.associateBy { it.downloadId }

        if (localUpdates.isNotEmpty() && networkUpdates.any { it.downloadId !in localUpdates }) {
            notificationHelper.showNewUpdatesNotification()
        }

        withContext(Dispatchers.IO) {
            // Merge local state into each network update and upsert into the DB.
            // Room's observeUpdates() Flow will emit automatically if anything changed.
            networkUpdates.forEach { networkUpdate ->
                val local = localUpdates[networkUpdate.downloadId]
                val update = if (local != null && local.status.persistentStatus > 0) {
                    networkUpdate.copy(status = local.status, file = local.file)
                } else {
                    networkUpdate
                }
                localDataSource.addUpdate(update)
            }

            // Delete temp files and DB entries for updates no longer advertised by the server.
            localUpdates.values.filter {
                it.downloadId !in networkIds && it.downloadId != Update.LOCAL_ID &&
                        it.downloadUrl != null
            }.forEach {
                it.file?.let { file ->
                    file.delete()
                    ParallelDownloadClient.deletePartFiles(file)
                }
                localDataSource.removeUpdate(it.downloadId)
            }
        }

        return System.currentTimeMillis()
    }

    /**
     * Fetches the latest full ROM package directly from the server, bypassing incremental deltas
     * and the newer-timestamp filter, upserts it into the local DB, and returns it.
     */
    suspend fun fetchFullUpdate(): Update? {
        if (!networkMonitor.currentNetworkState.isOnline) return null

        val networkUpdatesRaw = withContext(Dispatchers.IO) {
            networkDataSource.fetchUpdates()
        }
        val latest = networkUpdatesRaw.maxByOrNull { it.timestamp } ?: return null
        val fullUpdate = latest.toFullUpdate()
        val reachable = withContext(Dispatchers.IO) { isUpdateReachable(fullUpdate) }
        if (!reachable) return null

        withContext(Dispatchers.IO) {
            val existing = localDataSource.getUpdates().firstOrNull {
                it.downloadId == fullUpdate.downloadId
            }
            val merged = if (existing != null && existing.status.persistentStatus > 0) {
                fullUpdate.copy(status = existing.status, file = existing.file)
            } else {
                fullUpdate
            }
            localDataSource.addUpdate(merged)
        }
        return fullUpdate
    }

    private fun filterUpdates(update: Update): Boolean {
        val isCurrentBuild = update.timestamp == DeviceInfoUtils.buildDateTimestamp
        val isOlderBuild = update.timestamp < DeviceInfoUtils.buildDateTimestamp

        if (!DeviceInfoUtils.isDowngradingAllowed && (isOlderBuild || isCurrentBuild)) {
            Log.d(TAG, "${update.name} is not newer than the current build")
            return false
        }

        if (update.osSdkLevel < DeviceInfoUtils.sdkLevel) {
            Log.d(TAG, "${update.name} is older than current Android version")
            return false
        }
        return true
    }

    private fun isUpdateReachable(update: Update): Boolean {
        val url = update.downloadUrl ?: return true
        val reachable = networkDataSource.isUrlReachable(url)
        if (!reachable) {
            Log.w(TAG, "${update.name} is not reachable on CDN (HTTP 404/410), dropping")
        }
        return reachable
    }
}

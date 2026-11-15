/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.updater.data

data class DeviceMetadata(
    val maintainer: String? = null,
    val device: String? = null,
    val forum: String? = null,
    val telegram: String = DEFAULT_TELEGRAM,
    val paypal: String? = DEFAULT_PAYPAL,
) {
    companion object {
        const val DEFAULT_TELEGRAM = "https://t.me/+aErhUEdrIkY4YWY6"
        const val DEFAULT_PAYPAL = "https://www.tbank-online.com/rm/r_bfmwbAMMTz.WSlHwfDIiR/aJY3777024/"
    }
}

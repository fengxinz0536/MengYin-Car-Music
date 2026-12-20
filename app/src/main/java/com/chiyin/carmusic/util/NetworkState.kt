package com.chiyin.carmusic.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext

/**
 * 判断当前是否存在可用互联网：老系统（Android 5–8）只要求 INTERNET Capability，
 * Android 6+ 额外检查 VALIDATED，避免车机连上无外网的行车记录仪热点时误判为在线。
 */
fun isNetworkOnline(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val network = runCatching { manager.activeNetwork }.getOrNull() ?: return false
    val caps = runCatching { manager.getNetworkCapabilities(network) }.getOrNull() ?: return false
    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    ) {
        return false
    }
    return true
}

/**
 * Compose 可用的网络在线状态。使用 API 21 起可用的 registerNetworkCallback（不调用 API 24 的
 * registerDefaultNetworkCallback），保证 Android 5.x 老车机也能安全运行。
 */
@Composable
fun rememberNetworkOnline(): State<Boolean> {
    val context = LocalContext.current.applicationContext
    val state = mutableStateOf(isNetworkOnline(context))
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun refresh() {
                state.value = isNetworkOnline(context)
            }

            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refresh()
        }
        val registered = manager != null && runCatching {
            manager.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback,
            )
        }.isSuccess
        onDispose {
            if (registered) runCatching { manager?.unregisterNetworkCallback(callback) }
        }
    }
    return state
}

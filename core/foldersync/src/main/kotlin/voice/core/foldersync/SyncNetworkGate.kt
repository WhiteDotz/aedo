package voice.core.foldersync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Whether remote scopes can be attempted right now: a validated internet connection, not just a link. */
internal fun interface SyncNetworkGate {
  fun isOnline(): Boolean
}

internal class AndroidSyncNetworkGate(private val context: Context) : SyncNetworkGate {
  override fun isOnline(): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
      capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
  }
}

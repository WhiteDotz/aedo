package voice.features.remoteLibrary.addSource

import voice.core.remote.webdav.ProbeResult

data class AddRemoteSourceViewState(
  val url: String = "",
  val username: String = "",
  val password: String = "",
  val probing: Boolean = false,
  val probe: ProbeResult? = null,
  val urlError: RemoteUrlError? = null,
  val saving: Boolean = false,
) {
  val canSave: Boolean get() = probe is ProbeResult.Ok && !saving
}

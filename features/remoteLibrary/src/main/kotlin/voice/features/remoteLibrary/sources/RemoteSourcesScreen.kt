package voice.features.remoteLibrary.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.common.rootGraphAs
import voice.core.remote.RefreshResult
import voice.features.remoteLibrary.di.RemoteLibraryGraph
import voice.features.remoteLibrary.url.PasteUrlDialog
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import voice.core.strings.R as StringsR

@Composable
fun RemoteSourcesScreen() {
  val viewModel = retain { rootGraphAs<RemoteLibraryGraph>().remoteSourcesViewModel }
  val state = viewModel.viewState()
  val snackbar = remember { SnackbarHostState() }
  val resources = LocalResources.current
  LaunchedEffect(state.notice) {
    val notice = state.notice ?: return@LaunchedEffect
    val message = when (notice) {
      is RemoteSourcesNotice.ImportQueued -> resources.getString(StringsR.string.remote_import_queued)
      is RemoteSourcesNotice.Refreshed -> resources.getQuantityString(
        StringsR.plurals.remote_refresh_result_ok,
        notice.books,
        notice.books,
      )
      is RemoteSourcesNotice.RefreshFailed -> when (val result = notice.result) {
        RefreshResult.Unauthorized -> resources.getString(StringsR.string.remote_probe_unauthorized)
        is RefreshResult.Unreachable -> resources.getString(StringsR.string.remote_probe_unreachable, result.message)
        is RefreshResult.Ok -> resources.getQuantityString(
          StringsR.plurals.remote_refresh_result_ok,
          result.books,
          result.books,
        )
      }
    }
    snackbar.showSnackbar(message)
    viewModel.noticeShown()
  }
  var pasteUrl by remember { mutableStateOf(false) }
  if (pasteUrl) {
    PasteUrlDialog(
      onDismiss = { pasteUrl = false },
      onImport = { url ->
        pasteUrl = false
        viewModel.importUrl(url)
      },
    )
  }
  RemoteSourcesScreen(
    state = state,
    snackbar = snackbar,
    onRefresh = viewModel::refresh,
    onSyncNow = viewModel::syncNow,
    onDelete = viewModel::delete,
    onOnlyUnmeteredChange = viewModel::setOnlyUnmetered,
    onAddServer = viewModel::addServer,
    onPasteUrl = { pasteUrl = true },
    onOpenProfile = viewModel::openProfile,
    onBack = viewModel::close,
  )
}

@Composable
internal fun RemoteSourcesScreen(
  state: RemoteSourcesViewState,
  snackbar: SnackbarHostState,
  onRefresh: (String) -> Unit,
  onSyncNow: () -> Unit,
  onDelete: (String) -> Unit,
  onOnlyUnmeteredChange: (Boolean) -> Unit,
  onAddServer: () -> Unit,
  onPasteUrl: () -> Unit,
  onOpenProfile: (String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var pendingDelete by remember { mutableStateOf<RemoteSourceItem?>(null) }
  pendingDelete?.let { item ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text(stringResource(StringsR.string.remote_delete_confirm_title)) },
      text = { Text(stringResource(StringsR.string.remote_delete_confirm_message, item.source.label)) },
      confirmButton = {
        TextButton(
          enabled = item.source.id !in state.deleting,
          onClick = {
            pendingDelete = null
            onDelete(item.source.id)
          },
        ) {
          Text(stringResource(StringsR.string.remote_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) {
          Text(stringResource(StringsR.string.dialog_cancel))
        }
      },
    )
  }
  Scaffold(
    modifier = modifier,
    snackbarHost = { SnackbarHost(snackbar) },
    topBar = {
      TopAppBar(
        title = { Text(stringResource(StringsR.string.remote_sources_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(StringsR.string.close))
          }
        },
        actions = {
          IconButton(onClick = onPasteUrl) {
            Icon(Icons.Outlined.Link, contentDescription = stringResource(StringsR.string.remote_paste_url_title))
          }
          IconButton(onClick = onSyncNow) {
            Icon(Icons.Outlined.Sync, contentDescription = stringResource(StringsR.string.remote_sync_now))
          }
        },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = onAddServer,
        icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
        text = { Text(stringResource(StringsR.string.remote_add_server)) },
      )
    },
  ) { contentPadding ->
    LazyColumn(Modifier.padding(contentPadding)) {
      item(key = "wifi") {
        ListItem(
          headlineContent = { Text(stringResource(StringsR.string.remote_only_unmetered)) },
          trailingContent = { Switch(checked = state.onlyUnmetered, onCheckedChange = onOnlyUnmeteredChange) },
        )
      }
      item(key = "profile") {
        ListItem(
          modifier = Modifier.clickable(enabled = state.items.isNotEmpty()) {
            state.items.firstOrNull()?.let { onOpenProfile(it.source.id) }
          },
          leadingContent = { Icon(Icons.Outlined.Person, contentDescription = null) },
          headlineContent = {
            Text(
              state.profile?.let { stringResource(StringsR.string.remote_profile_current, it) }
                ?: stringResource(StringsR.string.remote_profile_none),
            )
          },
          supportingContent = if (state.items.isEmpty()) {
            { Text(stringResource(StringsR.string.remote_no_server_no_sync)) }
          } else {
            null
          },
        )
      }
      if (state.items.isEmpty()) {
        item(key = "empty") {
          Text(
            text = stringResource(StringsR.string.remote_sources_empty),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(24.dp),
          )
        }
      }
      items(state.items, key = { it.source.id }) { item ->
        val isRefreshing = item.refreshState is SourceRefreshState.Refreshing
        val isDeleting = item.source.id in state.deleting
        ListItem(
          leadingContent = { Icon(Icons.Outlined.Cloud, contentDescription = null) },
          headlineContent = { Text(item.source.label) },
          supportingContent = {
            Column {
              Text(item.source.baseUrl, style = MaterialTheme.typography.bodySmall)
              Text(item.statusText(), style = MaterialTheme.typography.bodySmall)
              item.refreshState.text()?.let { message ->
                Text(
                  text = message,
                  style = MaterialTheme.typography.bodySmall,
                  color = if (item.refreshState is SourceRefreshState.Error) {
                    MaterialTheme.colorScheme.error
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                )
              }
            }
          },
          trailingContent = {
            Row {
              IconButton(
                enabled = !isRefreshing && !isDeleting,
                onClick = { onRefresh(item.source.id) },
              ) {
                if (isRefreshing) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                  )
                } else {
                  Icon(Icons.Outlined.Refresh, contentDescription = stringResource(StringsR.string.remote_refresh))
                }
              }
              IconButton(
                enabled = !isDeleting,
                onClick = { pendingDelete = item },
              ) {
                if (isDeleting) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                  )
                } else {
                  Icon(Icons.Outlined.Delete, contentDescription = stringResource(StringsR.string.remote_delete))
                }
              }
            }
          },
        )
      }
    }
  }
}

@Composable
private fun RemoteSourceItem.statusText(): String {
  val status = status ?: return stringResource(StringsR.string.remote_sync_never)
  if (status.pending) return stringResource(StringsR.string.remote_sync_pending, status.lastError ?: "")
  val at = status.lastSuccessAt ?: return stringResource(StringsR.string.remote_sync_never)
  val formatted = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(at)
  return stringResource(StringsR.string.remote_last_sync, formatted)
}

@Composable
private fun SourceRefreshState.text(): String? = when (this) {
  SourceRefreshState.Idle -> null
  SourceRefreshState.Refreshing -> stringResource(StringsR.string.remote_refreshing)
  is SourceRefreshState.Done -> pluralStringResource(StringsR.plurals.remote_refresh_result_ok, books, books)
  is SourceRefreshState.Error -> when (result) {
    RefreshResult.Unauthorized -> stringResource(StringsR.string.remote_probe_unauthorized)
    is RefreshResult.Unreachable -> stringResource(StringsR.string.remote_probe_unreachable, result.message)
    is RefreshResult.Ok -> pluralStringResource(StringsR.plurals.remote_refresh_result_ok, result.books, result.books)
  }
}

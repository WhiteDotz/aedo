package voice.features.folderPicker.folderPicker

import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.core.data.folders.FolderType
import voice.features.folderPicker.FolderTypeIcon
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.core.strings.R as StringsR

@ContributesTo(AppScope::class)
interface FolderPickerGraph {
  val folderPickerViewModel: FolderPickerViewModel
}

@ContributesTo(AppScope::class)
interface FolderPickerProvider {

  @Provides
  @IntoSet
  fun folderPickerNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.FolderPicker> { key ->
    NavEntry(key) {
      FolderOverview()
    }
  }
}

@Composable
fun FolderOverview() {
  val viewModel: FolderPickerViewModel = retain<FolderPickerViewModel> {
    rootGraphAs<FolderPickerGraph>()
      .folderPickerViewModel
  }
  val viewState = viewModel.viewState()
  val snackbarHostState = remember { SnackbarHostState() }
  val resources = LocalResources.current
  var pendingDelete by remember { mutableStateOf<FolderPickerViewState.Item?>(null) }
  var lastRemoved by remember { mutableStateOf<FolderPickerViewState.Item?>(null) }
  LaunchedEffect(lastRemoved) {
    val removed = lastRemoved ?: return@LaunchedEffect
    val result = snackbarHostState.showSnackbar(
      message = resources.getString(StringsR.string.folder_removed),
      actionLabel = resources.getString(StringsR.string.undo),
    )
    if (result == SnackbarResult.ActionPerformed) {
      viewModel.restoreFolder(removed)
    }
    lastRemoved = null
  }
  FolderOverviewView(
    viewState = viewState,
    snackbarHostState = snackbarHostState,
    onAddClick = {
      viewModel.add()
    },
    onDeleteClick = {
      pendingDelete = it
    },
    onCloseClick = viewModel::onCloseClick,
  )
  pendingDelete?.let { item ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text(stringResource(StringsR.string.folder_remove_title)) },
      text = {
        Text(
          pluralStringResource(
            StringsR.plurals.folder_remove_message,
            item.bookCount,
            item.name,
            item.bookCount,
          ),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.removeFolder(item)
            lastRemoved = item
            pendingDelete = null
          },
        ) {
          Text(stringResource(StringsR.string.folder_remove_confirm))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) {
          Text(stringResource(StringsR.string.dialog_cancel))
        }
      },
    )
  }
}

@Composable
private fun FolderOverviewView(
  viewState: FolderPickerViewState,
  onAddClick: () -> Unit,
  onDeleteClick: (FolderPickerViewState.Item) -> Unit,
  snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
  onCloseClick: () -> Unit,
) {
  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      MediumTopAppBar(
        scrollBehavior = scrollBehavior,
        title = {
          Text(text = stringResource(StringsR.string.audiobook_folders_title))
        },
        navigationIcon = {
          IconButton(onClick = onCloseClick) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = stringResource(StringsR.string.close),
            )
          }
        },
      )
    },
    floatingActionButton = {
      val text = stringResource(id = StringsR.string.add)
      ExtendedFloatingActionButton(
        text = {
          Text(text)
        },
        onClick = {
          onAddClick()
        },
        icon = {
          Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = text,
          )
        },
      )
    },
  ) { contentPadding ->
    LazyColumn(contentPadding = contentPadding) {
      item { Spacer(modifier = Modifier.size(16.dp)) }
      items(viewState.items) { item ->
        ListItem(
          leadingContent = {
            FolderTypeIcon(folderType = item.folderType)
          },
          trailingContent = {
            IconButton(
              onClick = {
                onDeleteClick(item)
              },
              content = {
                Icon(
                  imageVector = Icons.Outlined.Delete,
                  contentDescription = stringResource(StringsR.string.folder_delete_named, item.name),
                )
              },
            )
          },
          headlineContent = {
            Text(text = item.name)
          },
        )
      }
    }
  }
}

@Suppress("ktlint:compose:preview-public-check")
@Composable
@Preview
fun FolderOverviewPreview() {
  FolderOverviewView(
    viewState = FolderPickerViewState(
      items = listOf(
        FolderPickerViewState.Item(
          name = "My Audiobooks",
          id = Uri.EMPTY,
          folderType = FolderType.Root,
        ),
        FolderPickerViewState.Item(
          name = "Bobiverse 1-4",
          id = Uri.EMPTY,
          folderType = FolderType.SingleFolder,
        ),
        FolderPickerViewState.Item(
          name = "Harry Potter 1",
          id = Uri.EMPTY,
          folderType = FolderType.SingleFile,
        ),
      ),
    ),
    onAddClick = { },
    onDeleteClick = {},
  ) {
  }
}

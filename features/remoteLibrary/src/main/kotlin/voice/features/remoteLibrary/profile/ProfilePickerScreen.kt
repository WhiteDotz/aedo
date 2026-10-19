package voice.features.remoteLibrary.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.common.rootGraphAs
import voice.features.remoteLibrary.di.RemoteLibraryGraph
import voice.navigation.Origin
import voice.core.strings.R as StringsR

@Composable
fun ProfilePickerScreen(
  sourceId: String,
  origin: Origin,
) {
  val viewModel = retain(sourceId, origin.name) { rootGraphAs<RemoteLibraryGraph>().profilePickerFactory.create(sourceId, origin) }
  val state by viewModel.state.collectAsState()
  ProfilePickerScreen(
    state = state,
    onChoose = viewModel::choose,
    onCreate = viewModel::create,
    onBack = viewModel::back,
  )
}

@Composable
internal fun ProfilePickerScreen(
  state: ProfilePickerViewState,
  onChoose: (String) -> Unit,
  onCreate: (String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var newName by remember { mutableStateOf("") }
  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = { Text(stringResource(StringsR.string.profile_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(StringsR.string.close))
          }
        },
      )
    },
  ) { contentPadding ->
    Column(Modifier.padding(contentPadding)) {
      Text(
        text = stringResource(StringsR.string.profile_explanation),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
      )
      if (state.current != null) {
        Text(
          text = stringResource(StringsR.string.profile_change_warning),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
      }
      if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
      state.error?.let {
        Text(
          text = stringResource(StringsR.string.profile_load_error, it),
          color = MaterialTheme.colorScheme.error,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
      }
      LazyColumn(Modifier.weight(1f)) {
        items(state.profiles, key = { it }) { profile ->
          ListItem(
            modifier = Modifier.clickable { onChoose(profile) },
            leadingContent = { Icon(Icons.Outlined.Person, contentDescription = null) },
            headlineContent = { Text(profile) },
            trailingContent = { if (profile == state.current) Icon(Icons.Outlined.Check, contentDescription = null) },
          )
        }
      }
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = newName,
          onValueChange = { newName = it },
          label = { Text(stringResource(StringsR.string.profile_new_hint)) },
          isError = state.invalidName,
          supportingText = if (state.invalidName) {
            { Text(stringResource(StringsR.string.profile_invalid)) }
          } else {
            null
          },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        Button(onClick = { onCreate(newName) }, enabled = newName.isNotBlank()) {
          Text(stringResource(StringsR.string.profile_new))
        }
      }
    }
  }
}

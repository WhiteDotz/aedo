package voice.features.remoteLibrary.addSource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import voice.core.common.rootGraphAs
import voice.core.remote.webdav.ProbeResult
import voice.features.remoteLibrary.di.RemoteLibraryGraph
import voice.navigation.Origin
import voice.core.strings.R as StringsR

@Composable
fun AddRemoteSourceScreen(origin: Origin) {
  val viewModel = retain(origin.name) { rootGraphAs<RemoteLibraryGraph>().addRemoteSourceFactory.create(origin) }
  val state by viewModel.state.collectAsState()
  AddRemoteSourceScreen(
    state = state,
    onUrlChange = viewModel::onUrlChange,
    onUsernameChange = viewModel::onUsernameChange,
    onPasswordChange = viewModel::onPasswordChange,
    onProbe = viewModel::probe,
    onSave = viewModel::save,
    onBack = viewModel::back,
  )
}

@Composable
internal fun AddRemoteSourceScreen(
  state: AddRemoteSourceViewState,
  onUrlChange: (String) -> Unit,
  onUsernameChange: (String) -> Unit,
  onPasswordChange: (String) -> Unit,
  onProbe: () -> Unit,
  onSave: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val urlErrorText = when (state.urlError) {
    null -> null
    RemoteUrlError.Invalid -> StringsR.string.remote_probe_invalid_url
    RemoteUrlError.CredentialsInUrl -> StringsR.string.remote_url_error_userinfo
    RemoteUrlError.InsecureHttp -> StringsR.string.remote_url_error_http_private_only
  }
  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = { Text(stringResource(StringsR.string.remote_add_source_title)) },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(StringsR.string.close))
          }
        },
      )
    },
  ) { contentPadding ->
    Column(
      modifier = Modifier
        .padding(contentPadding)
        .padding(horizontal = 24.dp)
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(stringResource(StringsR.string.remote_add_source_explanation), style = MaterialTheme.typography.bodyLarge)
      OutlinedTextField(
        value = state.url,
        onValueChange = onUrlChange,
        label = { Text(stringResource(StringsR.string.remote_url_label)) },
        placeholder = { Text(stringResource(StringsR.string.remote_url_hint)) },
        isError = urlErrorText != null,
        supportingText = if (urlErrorText != null) {
          { Text(stringResource(urlErrorText)) }
        } else {
          null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedTextField(
        value = state.username,
        onValueChange = onUsernameChange,
        label = { Text(stringResource(StringsR.string.remote_username_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedTextField(
        value = state.password,
        onValueChange = onPasswordChange,
        label = { Text(stringResource(StringsR.string.remote_password_label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedButton(onClick = onProbe, enabled = !state.probing, modifier = Modifier.fillMaxWidth()) {
        if (state.probing) {
          CircularProgressIndicator(
            modifier = Modifier.height(18.dp),
          )
        } else {
          Text(stringResource(StringsR.string.remote_probe))
        }
      }
      state.probe?.let { ProbeResultText(it) }
      Spacer(Modifier.height(8.dp))
      Button(onClick = onSave, enabled = state.canSave, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(StringsR.string.remote_save))
      }
    }
  }
}

@Composable
internal fun ProbeResultText(result: ProbeResult) {
  val (text, error) = when (result) {
    is ProbeResult.Ok -> pluralStringResource(StringsR.plurals.remote_probe_ok, result.entries, result.entries) to false
    ProbeResult.Unauthorized -> stringResource(StringsR.string.remote_probe_unauthorized) to true
    ProbeResult.NotFound -> stringResource(StringsR.string.remote_probe_not_found) to true
    is ProbeResult.Unreachable -> stringResource(StringsR.string.remote_probe_unreachable, result.message) to true
  }
  Text(
    text = text,
    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.bodyMedium,
  )
}

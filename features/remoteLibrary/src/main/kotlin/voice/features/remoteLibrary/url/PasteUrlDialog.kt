package voice.features.remoteLibrary.url

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import voice.core.strings.R as StringsR

/** Asks for a direct link to an audiobook file or zip. */
@Composable
fun PasteUrlDialog(
  onDismiss: () -> Unit,
  onImport: (String) -> Unit,
) {
  var url by remember { mutableStateOf("") }
  val valid = url.trim().toHttpUrlOrNull() != null
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(StringsR.string.remote_paste_url_title)) },
    text = {
      OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        placeholder = { Text(stringResource(StringsR.string.remote_paste_url_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(onClick = { onImport(url.trim()) }, enabled = valid) { Text(stringResource(StringsR.string.remote_import)) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(StringsR.string.dialog_cancel)) }
    },
  )
}

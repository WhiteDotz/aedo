package voice.features.settings.views

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.logging.diagnostic.DiagnosticLog
import voice.core.logging.diagnostic.DiagnosticRedaction
import voice.navigation.Destination
import voice.navigation.NavEntryProvider
import voice.navigation.Navigator
import voice.core.strings.R as StringsR

@ContributesTo(AppScope::class)
interface DiagnosticsLogGraph {
  val diagnosticLog: DiagnosticLog
  val navigator: Navigator
}

@ContributesTo(AppScope::class)
interface DiagnosticsLogNavEntryProvider {

  @Provides
  @IntoSet
  fun diagnosticsLogNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.DiagnosticsLog> { key ->
    NavEntry(key) {
      DiagnosticsLogScreen()
    }
  }
}

@Composable
fun DiagnosticsLogScreen() {
  val graph = rootGraphAs<DiagnosticsLogGraph>()
  DiagnosticsLogScreen(
    diagnosticLog = graph.diagnosticLog,
    onClose = graph.navigator::goBack,
  )
}

@Composable
internal fun DiagnosticsLogScreen(
  diagnosticLog: DiagnosticLog,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var entries by remember { mutableStateOf<List<String>>(emptyList()) }
  var levelFilter by remember { mutableStateOf<LevelFilter>(LevelFilter.ALL) }

  // The filter hides entries but never changes what Copy and Share send: a report must stay complete.
  val visibleEntries = remember(entries, levelFilter) { filterEntriesByLevel(entries, levelFilter) }

  val copiedMessage = stringResource(StringsR.string.diagnostics_copied)
  val clearedMessage = stringResource(StringsR.string.diagnostics_cleared)
  val shareTitle = stringResource(StringsR.string.diagnostics_log_title)

  fun currentContent(): String = shareableDiagnosticContent(entries)

  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
  Scaffold(
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        scrollBehavior = scrollBehavior,
        title = {
          Text(stringResource(StringsR.string.diagnostics_log_title))
        },
        navigationIcon = {
          IconButton(onClick = onClose) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(StringsR.string.close),
            )
          }
        },
      )
    },
    bottomBar = {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
      ) {
        TextButton(
          onClick = {
            val clipboard = context.getSystemService<ClipboardManager>() ?: return@TextButton
            clipboard.setPrimaryClip(ClipData.newPlainText(shareTitle, currentContent()))
            scope.launch {
              snackbarHostState.showSnackbar(copiedMessage)
            }
          },
          enabled = entries.isNotEmpty(),
        ) {
          Text(stringResource(StringsR.string.diagnostics_copy))
        }
        FilledTonalButton(
          onClick = {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
              type = "text/plain"
              putExtra(Intent.EXTRA_TEXT, currentContent())
            }
            context.startActivity(Intent.createChooser(sendIntent, shareTitle))
          },
          enabled = entries.isNotEmpty(),
        ) {
          Text(stringResource(StringsR.string.diagnostics_share))
        }
        TextButton(
          onClick = {
            diagnosticLog.clear()
            entries = emptyList()
            scope.launch {
              snackbarHostState.showSnackbar(clearedMessage)
            }
          },
          enabled = entries.isNotEmpty(),
        ) {
          Text(stringResource(StringsR.string.diagnostics_clear))
        }
      }
    },
  ) { contentPadding ->
    LaunchedEffect(diagnosticLog) {
      entries = diagnosticLog.entries()
    }
    if (entries.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(contentPadding)
          .padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(StringsR.string.diagnostics_empty),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(contentPadding),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          LevelFilter.entries.forEach { level ->
            FilterChip(
              selected = levelFilter == level,
              onClick = { levelFilter = level },
              label = { Text(stringResource(level.label)) },
            )
          }
        }
        if (visibleEntries.isEmpty()) {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(32.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = stringResource(StringsR.string.diagnostics_filter_empty),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          // Newest first, so the event that triggered the report is visible without scrolling.
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = 8.dp,
              bottom = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(visibleEntries.reversed()) { entry ->
              Text(
                text = entry,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
              )
            }
          }
        }
      }
    }
  }
}

/** Cheap level filter over the raw entries: the severity is the third `|`-separated field of the header line. */
internal enum class LevelFilter(@StringRes val label: Int) {
  ALL(StringsR.string.diagnostics_filter_all),
  EVENTS(StringsR.string.diagnostics_filter_events),
  PROBLEMS(StringsR.string.diagnostics_filter_problems),
  ;

  fun matches(severity: String?): Boolean = when (this) {
    ALL -> true
    // Context events are written either as EVENTO or as the Info level of the shared Logger.
    EVENTS -> severity == "EVENTO" || severity == "INFO"
    PROBLEMS -> severity == "AVISO" || severity == "ERROR"
  }
}

internal fun filterEntriesByLevel(
  entries: List<String>,
  filter: LevelFilter,
): List<String> = if (filter == LevelFilter.ALL) entries else entries.filter { filter.matches(severityOf(it)) }

/** Everything Copy and Share send goes through the same redaction layer, even if a log came from an older build. */
internal fun shareableDiagnosticContent(entries: List<String>): String = DiagnosticRedaction.redact(entries.joinToString("\n"))

/** The severity of one entry, read from its header line; continuation lines belong to the entry above. */
internal fun severityOf(entry: String): String? = entry
  .lineSequence()
  .first()
  .split(" | ")
  .getOrNull(2)

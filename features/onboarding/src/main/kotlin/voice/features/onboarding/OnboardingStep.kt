package voice.features.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import voice.core.strings.R as StringsR

/** How much of the welcome is left, where the top bar title would otherwise be blank. */
@Composable
internal fun OnboardingStep(step: Int) {
  Text(
    text = stringResource(StringsR.string.onboarding_step, step, STEP_COUNT),
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

private const val STEP_COUNT = 3

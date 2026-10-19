package voice.core.ui

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo

@ContributesTo(AppScope::class)
interface SharedGraph {

  val themeModeState: ThemeModeState
}

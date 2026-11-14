package voice.navigation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import voice.core.logging.api.Logger

@SingleIn(AppScope::class)
@Inject
class Navigator {

  private val _navigationCommands = MutableSharedFlow<NavigationCommand>(extraBufferCapacity = 10)
  val navigationCommands: Flow<NavigationCommand> get() = _navigationCommands

  private val scope = MainScope()

  fun goTo(destination: Destination) {
    // Screen context for the diagnostic log: which section was open when something went wrong.
    (destination as? Destination.Compose)?.let {
      Logger.i("Pantalla: ${it.trackingName}")
    }
    scope.launch {
      _navigationCommands.emit(NavigationCommand.GoTo(destination))
    }
  }

  fun goBack() {
    scope.launch {
      _navigationCommands.emit(NavigationCommand.GoBack)
    }
  }

  fun setRoot(destination: Destination.Compose) {
    Logger.i("Pantalla (raíz): ${destination.trackingName}")
    scope.launch {
      _navigationCommands.emit(NavigationCommand.SetRoot(destination))
    }
  }
}

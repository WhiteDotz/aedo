package voice.features.remoteLibrary.di

import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.features.remoteLibrary.addSource.AddRemoteSourceScreen
import voice.features.remoteLibrary.addSource.AddRemoteSourceViewModel
import voice.features.remoteLibrary.profile.ProfilePickerScreen
import voice.features.remoteLibrary.profile.ProfilePickerViewModel
import voice.features.remoteLibrary.sources.RemoteSourcesScreen
import voice.features.remoteLibrary.sources.RemoteSourcesViewModel
import voice.navigation.Destination
import voice.navigation.NavEntryProvider

@ContributesTo(AppScope::class)
interface RemoteLibraryGraph {
  val addRemoteSourceFactory: AddRemoteSourceViewModel.Factory
  val profilePickerFactory: ProfilePickerViewModel.Factory
  val remoteSourcesViewModel: RemoteSourcesViewModel
}

@ContributesTo(AppScope::class)
interface RemoteLibraryProvider {

  @Provides
  @IntoSet
  fun addRemoteSourceNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.AddRemoteSource> { key ->
    NavEntry(key) { AddRemoteSourceScreen(origin = key.origin) }
  }

  @Provides
  @IntoSet
  fun profilePickerNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.ProfilePicker> { key ->
    NavEntry(key) { ProfilePickerScreen(sourceId = key.sourceId, origin = key.origin) }
  }

  @Provides
  @IntoSet
  fun remoteSourcesNavEntryProvider(): NavEntryProvider<*> = NavEntryProvider<Destination.RemoteSources> { key ->
    NavEntry(key) { RemoteSourcesScreen() }
  }
}

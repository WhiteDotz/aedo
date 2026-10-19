package voice.core.foldersync

import voice.core.data.BookContent

/** The name the listener typed, or null when the book still carries the name from its files. */
internal val BookContent.customName: String?
  get() = name.takeIf { nameOverridden }

/** The name from the files, or null when it is unknown because the listener renamed the book. */
internal val BookContent.filesName: String?
  get() = name.takeUnless { nameOverridden }

/**
 * Takes over a synced name. Null means "back to the files' name", which the next re-parse restores; a name the
 * files already carry is no rename at all.
 */
internal fun BookContent.withSyncedName(value: String?): BookContent = when {
  value == null -> copy(nameOverridden = false)
  value == filesName -> this
  else -> copy(name = value, nameOverridden = true)
}

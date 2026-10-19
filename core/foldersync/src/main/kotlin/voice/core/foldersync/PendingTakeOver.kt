package voice.core.foldersync

import voice.core.data.BookId

/**
 * A newer place from another device for the book the listener has open and paused. It is applied when they come
 * back to it (open the player, press play), and can be undone, which makes this device the newer one.
 *
 * @param from where this device was, so undo can go back; its playedAt is the old one
 * @param deviceLabel how the other device introduced itself, for the notice
 */
data class PendingTakeOver(
  val bookId: BookId,
  val from: TakenOverPosition,
  val fromSpeed: Float,
  val to: TakenOverPosition,
  val speed: Float,
  val deviceLabel: String?,
)

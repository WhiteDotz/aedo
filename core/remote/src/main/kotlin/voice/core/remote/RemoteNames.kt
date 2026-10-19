package voice.core.remote

/** How a server entry is shown before its tags are known: the folder or file name, minus Libation's `[ASIN]`. */
public object RemoteNames {

  private val trailingBracketGroup = Regex("""\s*\[[^\[\]]*]\s*$""")
  private val audioExtension = Regex("""\.(m4b|m4a|mp3|mp4|ogg|oga|opus|flac|wav|aac|mka|mkv|webm|awb|wma)$""", RegexOption.IGNORE_CASE)

  /** `La tregua [The Truce] [8420438502]` → `La tregua [The Truce]`; `Suelto [B0X].mp3` → `Suelto`. */
  public fun displayName(entryName: String): String {
    val base = entryName.replace(audioExtension, "")
    return base.replace(trailingBracketGroup, "").ifBlank { entryName }
  }
}

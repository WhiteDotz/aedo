package voice.core.data.folders

public enum class FolderType {
  SingleFile,
  SingleFolder,
  Root,
  Author,

  /**
   * The app-owned download root (a `file://` uri, no SAF grant): `<root>/<source>/<book folder or single file>`,
   * so it scans like [Author] with the source folder in the author position.
   */
  Downloads,
}

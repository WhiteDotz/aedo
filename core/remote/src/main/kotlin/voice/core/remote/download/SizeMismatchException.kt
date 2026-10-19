package voice.core.remote.download

import java.io.IOException

/** The server's `getcontentlength` and what arrived differ; the partial file is kept for another try. */
public class SizeMismatchException(
  public val expected: Long,
  public val actual: Long,
) : IOException("expected $expected bytes, got $actual")

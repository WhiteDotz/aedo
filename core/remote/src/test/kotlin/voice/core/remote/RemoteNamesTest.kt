package voice.core.remote

import io.kotest.matchers.shouldBe
import org.junit.Test

class RemoteNamesTest {

  @Test
  fun `strips only the trailing bracket group`() {
    RemoteNames.displayName("La tregua [The Truce] [8420438502]") shouldBe "La tregua [The Truce]"
    RemoteNames.displayName("El túnel [B0DNNQXDDM]") shouldBe "El túnel"
    RemoteNames.displayName("Sin corchetes") shouldBe "Sin corchetes"
  }

  @Test
  fun `drops the audio extension of a single file book`() {
    RemoteNames.displayName("Suelto [B0X].mp3") shouldBe "Suelto"
    RemoteNames.displayName("Dr. Who.m4b") shouldBe "Dr. Who"
  }
}

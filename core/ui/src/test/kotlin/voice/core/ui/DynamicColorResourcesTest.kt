package voice.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

class DynamicColorResourcesTest {

  @Test
  fun `night dynamic primary uses a light accent tone matching the dark scheme`() {
    val dayPrimary = dynamicPrimary(resourceFile("values-v31/colors.xml"))
    val nightPrimary = dynamicPrimary(resourceFile("values-night-v31/colors.xml"))

    assertEquals("@android:color/system_accent1_600", dayPrimary)
    assertEquals("@android:color/system_accent1_200", nightPrimary)
    assertNotEquals(dayPrimary, nightPrimary)
  }

  private fun dynamicPrimary(file: File): String {
    val match = Regex("""<color name="dynamic_primary40">([^<]+)</color>""").find(file.readText())
    return requireNotNull(match) { "dynamic_primary40 missing from ${file.path}" }.groupValues[1].trim()
  }

  private fun resourceFile(relative: String): File {
    val roots = listOf("core/ui/src/main/res/$relative", "src/main/res/$relative")
    val userDir = requireNotNull(System.getProperty("user.dir"))
    var directory: File? = File(userDir).absoluteFile
    while (directory != null) {
      roots.forEach { root ->
        val candidate = File(directory, root)
        if (candidate.isFile) return candidate
      }
      directory = directory.parentFile
    }
    error("Resource $relative not found from ${System.getProperty("user.dir")}")
  }
}

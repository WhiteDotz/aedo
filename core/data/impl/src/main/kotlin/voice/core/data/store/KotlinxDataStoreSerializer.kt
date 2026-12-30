package voice.core.data.store

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal class KotlinxDataStoreSerializer<T>(
  override val defaultValue: T,
  private val json: Json,
  private val serializer: KSerializer<T>,
) : Serializer<T> {

  @OptIn(ExperimentalSerializationApi::class)
  override suspend fun readFrom(input: InputStream): T = try {
    json.decodeFromStream(serializer, input)
  } catch (e: CancellationException) {
    throw e
  } catch (e: IOException) {
    throw e
  } catch (e: Exception) {
    // DataStore only calls ReplaceFileCorruptionHandler for CorruptionException; decoding errors
    // must be wrapped or a corrupt JSON file would poison the store instead of resetting to default.
    throw CorruptionException("Failed to decode DataStore file", e)
  }

  @OptIn(ExperimentalSerializationApi::class)
  override suspend fun writeTo(
    t: T,
    output: OutputStream,
  ) {
    json.encodeToStream(serializer, t, output)
  }
}

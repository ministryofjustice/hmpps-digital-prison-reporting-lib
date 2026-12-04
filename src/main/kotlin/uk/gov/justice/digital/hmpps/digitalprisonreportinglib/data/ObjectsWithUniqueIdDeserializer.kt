package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Dashboard
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Dataset
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Datasource
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Report

fun <T> Collection<T>.duplicateKeys(
  keySelector: (T) -> String,
): Set<String> = asSequence()
  .map(keySelector)
  .groupingBy { it }
  .eachCount()
  .filterValues { it > 1 }
  .keys

// Ensure there's always at least one alphanumeric character in the id, along with any number of the permissible symbols
val URL_VALID_ID_REGEX = "^[_.~-]*[0-9A-Za-z][0-9A-Za-z_.~-]*\$".toRegex()

// Always have at least one alphanumeric character, allow anything else except control characters (\n, \t, NUL etc) or whitespace characters
val NON_URL_VALID_ID_REGEX = "^[^\\s\\p{Cntrl}]*[0-9A-Za-z][^\\s\\p{Cntrl}]*\$".toRegex()

abstract class ObjectsWithUniqueIdDeserializer<T>(
  private val singleObjectSerializer: KSerializer<T>,
  private val getId: (T) -> String,
  private val jsonPath: String,
  private val regex: Regex,
) : KSerializer<List<T>> {

  private val serializer: KSerializer<List<T>> by lazy { ListSerializer(singleObjectSerializer) }

  override val descriptor: SerialDescriptor = serializer.descriptor

  override fun deserialize(decoder: Decoder): List<T> {
    val objects = serializer.deserialize(decoder)
    val firstInvalidIdObject = objects.firstOrNull { !getId(it).matches(regex) }
    if (firstInvalidIdObject != null) {
      throw SerializationException("ID \"${getId(firstInvalidIdObject)}\" contained invalid characters at $jsonPath[${objects.indexOf(firstInvalidIdObject)}]")
    }

    val duplicateIds = objects.duplicateKeys(getId)

    if (duplicateIds.isNotEmpty()) {
      throw SerializationException(
        "Duplicate IDs found: ${duplicateIds.joinToString()} at $jsonPath",
      )
    }

    return objects
  }

  override fun serialize(encoder: Encoder, value: List<T>) = serializer.serialize(encoder, value)
}

class ProductDefinitionDatasetIdDeserializer :
  ObjectsWithUniqueIdDeserializer<Dataset>(
    Dataset.serializer(),
    Dataset::id,
    "$.dataset",
    NON_URL_VALID_ID_REGEX,
  )

class ProductDefinitionDatasourceIdDeserializer :
  ObjectsWithUniqueIdDeserializer<Datasource>(
    Datasource.serializer(),
    Datasource::id,
    "$.datasource",
    NON_URL_VALID_ID_REGEX,
  )

class ProductDefinitionReportIdDeserializer :
  ObjectsWithUniqueIdDeserializer<Report>(
    Report.serializer(),
    Report::id,
    "$.report",
    URL_VALID_ID_REGEX,
  )

class ProductDefinitionDashboardIdDeserializer :
  ObjectsWithUniqueIdDeserializer<Dashboard>(
    Dashboard.serializer(),
    Dashboard::id,
    "$.dashboard",
    URL_VALID_ID_REGEX,
  )

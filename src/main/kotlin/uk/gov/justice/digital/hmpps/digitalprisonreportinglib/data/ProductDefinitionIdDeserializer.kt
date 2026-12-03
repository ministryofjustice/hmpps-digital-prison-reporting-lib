package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive

class ProductDefinitionIdDeserializer : KSerializer<String> {

  override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ProductDefinition.id", PrimitiveKind.STRING)

  override fun deserialize(decoder: Decoder): String {
    val element = (decoder as JsonDecoder).decodeJsonElement()
    if (element !is JsonPrimitive || !element.isString) {
      throw SerializationException("Unexpected element type $element at $.id")
    }

    val stringElement = element.content
    if (stringElement.isBlank()) {
      throw SerializationException("ID was blank at $.id")
    }
    if (!stringElement.matches(URL_VALID_ID_REGEX.toRegex())) {
      throw SerializationException("ID $stringElement contained invalid characters at $.id")
    }
    return stringElement
  }

  override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

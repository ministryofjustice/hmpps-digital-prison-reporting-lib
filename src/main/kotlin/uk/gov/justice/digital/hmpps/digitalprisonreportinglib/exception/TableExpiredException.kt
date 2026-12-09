package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.exception

class TableExpiredException(val tableId: String, val externalSchema: String? = "reports") : RuntimeException("Table $externalSchema.$tableId has expired.")

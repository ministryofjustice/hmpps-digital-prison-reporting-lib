package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.ConfiguredApiRepositoryTest.AllMovements.externalMovementOriginCaseloadDirectionIn
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ParameterType
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ReportField
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.SchemaField
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Visible
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service.FormulaEngine.FormulaExecutionMode.CSV_EXPORT
import java.lang.IllegalArgumentException
import java.time.LocalDate
import java.util.*

class FormulaEngineTest {

  companion object {
    private const val NAME = "name"
    private const val DATE = "date"
    private const val MONEY = "money"
    private const val DESTINATION = "destination"
    private const val DESTINATION_CODE = "destination_code"
    private const val PRISON_NUMBER = "prison_number"
    private const val HOST = "https://digital-prison-reporting-mi-\${env}.hmpps.service.justice.gov.uk"
    private const val EXPECTED_HOST = "https://digital-prison-reporting-mi-dev.hmpps.service.justice.gov.uk"
  }

  @Test
  fun `Formula engine should interpolate vars correctly`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${destination}",
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "Manchester",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine can interpolate multiple fields`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${destination}:\${destination_code}:\${name}",
      ),
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
      ),
      ReportField(
        name = "\$ref:name",
        display = "Name",
        visible = Visible.TRUE,
      ),
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "Manchester:MNCH:LastName6, F",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine can interpolate fields as long as they are part of the row`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${destination}:\${destination_code}:\${name}",
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "Manchester:MNCH:LastName6, F",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine can interpolate fields as long as they are part of the row even if they are not part of the report fields`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${destination}:\${name}",
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "Manchester:LastName6, F",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine ignores fields with empty string formulas and without any formulas`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "",
      ),
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
      ),
      ReportField(
        name = "\$ref:name",
        display = "Name",
        visible = Visible.TRUE,
      ),
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(row, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine does not apply any formulas given an empty list of report fields`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(emptyList())
    assertEquals(row, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs the raw formula as the field value for invalid formulas`() {
    val row: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${non_existing}",
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "LastName6, F",
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "\${non_existing}",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs empty String for null fields with formulas`() {
    val row: Map<String, Any?> = mapOf(
      NAME to null,
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${name}",
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to null,
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs correct html for make_url formula when new tab is true`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},TRUE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination_code",
        display = "Destination Code",
        visible = Visible.TRUE,
        formula = "\${destination}:\${destination_code}:\${name}",
      ),
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
      ),
      ReportField(
        name = "\$ref:name",
        display = "Name",
        visible = Visible.TRUE,
      ),
      ReportField(
        name = "\$ref:prison_number",
        display = "Prison Number",
        visible = Visible.TRUE,
        formula = makeUrlFormula,

      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to "<a href=\'https://prisoner-test.digital.prison.service.justice.gov.uk/prisoner/${prisonNumber}\' class=\"govuk-link\" rel=\"noreferrer noopener\" target=\"_blank\">$name</a>",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "Manchester:MNCH:LastName6, F",
    )
    val formulaEngine = FormulaEngine(reportFields, "test")
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs correct html for make_url formula when new tab is false`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},FALSE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "<a href=\'https://prisoner-dev.digital.prison.service.justice.gov.uk/prisoner/${prisonNumber}\' class=\"govuk-link\" >$name</a>",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields, "dev")
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs correct html for make_url formula when there is no env`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},FALSE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "<a href=\'https://prisoner.digital.prison.service.justice.gov.uk/prisoner/${prisonNumber}\' class=\"govuk-link\" >$name</a>",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @ParameterizedTest
  @CsvSource(
    value = [
      "dev, dev.",
      "test, test.",
      "null,''",
    ],
    nullValues = ["null"],
  )
  fun `Formula engine outputs correct html for make_url formula when the env is at the start of the host url`(environment: String?, result: String?) {
    val makeUrlFormula = "make_url('https://\${env}.moic.service.justice.gov.uk/prisons/\${prison_caseload}/prisoners/\${nomis_offender_id}/allocation/history',\${nomis_offender_id},TRUE)"
    val prisonCaseload = "DEF"
    val nomisOffenderId = "ABC123"
    val prisonCaseloadName = "prison_caseload"
    val nomisOffenderIdName = "nomis_offender_id"
    val row: Map<String, Any> = mapOf(
      prisonCaseloadName to prisonCaseload,
      nomisOffenderIdName to nomisOffenderId,
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:nomis_offender_id",
        display = "NOMS ID",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      prisonCaseloadName to prisonCaseload,
      nomisOffenderIdName to "<a href=\'https://${result}moic.service.justice.gov.uk/prisons/$prisonCaseload/prisoners/$nomisOffenderId/allocation/history' class=\"govuk-link\" rel=\"noreferrer noopener\" target=\"_blank\">$nomisOffenderId</a>",
    )
    val formulaEngine = FormulaEngine(reportFields, environment)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine outputs the html for make_url formula with empty strings in place of null row values`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},FALSE)"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to null,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to null,
      DESTINATION to "<a href=\'https://prisoner.digital.prison.service.justice.gov.uk/prisoner/\' class=\"govuk-link\" >$name</a>",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine returns the value as it is without converting to HTML when the make_url formula is executed in CSV mode`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},FALSE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
      ReportField(
        name = "\$ref:$NAME",
        display = "Name And Number",
        visible = Visible.TRUE,
        formula = "\${$NAME} and \${$PRISON_NUMBER}",
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to "$name and $prisonNumber",
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields = reportFields, executionMode = CSV_EXPORT)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @ParameterizedTest
  @CsvSource(
    "dd/MM/yyyy, 01/06/2023",
    "dd/MM/yyyy hh:mm, 01/06/2023 12:00",
  )
  fun `Formula engine formats the datetime based on the provided format in the format_date formula`(dateFormat: String, expectedDate: String) {
    val formatDateFormula = "format_date(\${date}, '$dateFormat')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to expectedDate,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @ParameterizedTest
  @CsvSource(
    "dd/MM/yyyy, 01/06/2023",
    "dd/MM/yyyy hh:mm, 01/06/2023 12:00",
  )
  fun `Formula engine formats the datetime based on the provided format in the format_date formula regardless of the date column name`(dateFormat: String, expectedDate: String) {
    val formatDateFormula = "format_date(\${date1}, '$dateFormat')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      "date1" to externalMovementOriginCaseloadDirectionIn.time,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date1",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      "date1" to expectedDate,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine formats the date based on the provided format in the format_date formula`() {
    val formatDateFormula = "format_date(\${date}, 'dd/MM/yyyy')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to LocalDate.of(2023, 6, 1),
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to "01/06/2023",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine returns an empty string for a null date and the format_date formula does not error`() {
    val formatDateFormula = "format_date(\${date}, 'dd/MM/yyyy')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to null,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to "",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine throws an error for an unrecognised date type`() {
    val formatDateFormula = "format_date(\${date}, 'dd/MM/yyyy')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to "I'm not a date",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val formulaEngine = FormulaEngine(reportFields)

    val exception = assertThrows<IllegalArgumentException> { formulaEngine.applyFormulas(row) }

    assertThat(exception.message)
      .startsWith("Could not parse date:")
      .endsWith(", of type class kotlin.String")
  }

  @Test
  fun `Formula engine accepts java Date`() {
    val formatDateFormula = "format_date(\${date}, 'dd/MM/yyyy')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to Date(0),
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to "01/01/1970",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine accepts SQL Date`() {
    val formatDateFormula = "format_date(\${date}, 'dd/MM/yyyy')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to java.sql.Date(0),
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:date",
        display = "Date",
        visible = Visible.TRUE,
        formula = formatDateFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      DATE to "01/01/1970",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine accepts various different numerical inputs and formulae, and formats them correctly`() {
    val formulae = arrayOf("#,##0.00", "#,###", "##.##")
    val inputs = arrayOf<Number>(123, 123.00, 123.53, 1231.01)
    testFormatNumber(formulae[0], inputs[0], "123.00")
    testFormatNumber(formulae[1], inputs[0], "123")
    testFormatNumber(formulae[2], inputs[0], "123")

    testFormatNumber(formulae[0], inputs[1], "123.00")
    testFormatNumber(formulae[1], inputs[1], "123")
    testFormatNumber(formulae[2], inputs[1], "123")

    testFormatNumber(formulae[0], inputs[2], "123.53")
    testFormatNumber(formulae[1], inputs[2], "124")
    testFormatNumber(formulae[2], inputs[2], "123.53")

    testFormatNumber(formulae[0], inputs[3], "1,231.01")
    testFormatNumber(formulae[1], inputs[3], "1,231")
    testFormatNumber(formulae[2], inputs[3], "1231.01")
  }

  @Test
  fun `formula engine uses the default value provided to the default_value formula if the first parameter is null or empty`() {
    val defaultValueFormula = "default_value(\${prison_number},'-')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to null,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$PRISON_NUMBER",
        display = PRISON_NUMBER,
        visible = Visible.TRUE,
        formula = defaultValueFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to "-",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine uses the first parameter value provided to the default_value formula when this is not null or empty`() {
    val defaultValueFormula = "default_value(\${prison_number},'-')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to "A123",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$PRISON_NUMBER",
        display = PRISON_NUMBER,
        visible = Visible.TRUE,
        formula = defaultValueFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      PRISON_NUMBER to "A123",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine makes all characters lowercase when lower function is called`() {
    val lowerCaseFormula = "lower(\${name})"
    val row: Map<String, Any?> = mapOf(
      NAME to "LastName6, F",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$NAME",
        display = NAME,
        visible = Visible.TRUE,
        formula = lowerCaseFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to "lastname6, f",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine makes all characters uppercase when upper function is called`() {
    val lowerCaseFormula = "upper(\${name})"
    val row: Map<String, Any?> = mapOf(
      NAME to "LastName6, F",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$NAME",
        display = NAME,
        visible = Visible.TRUE,
        formula = lowerCaseFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to "LASTNAME6, F",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine makes first character of every word uppercase and the rest lowercase when wordcap function is called`() {
    val lowerCaseFormula = "wordcap(\${name})"
    val row: Map<String, Any?> = mapOf(
      NAME to "JoHN D, sMiTh",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$NAME",
        display = NAME,
        visible = Visible.TRUE,
        formula = lowerCaseFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to "John D, Smith",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine makes first character of every word uppercase and the rest lowercase when proper function is called`() {
    val lowerCaseFormula = "proper(\${name})"
    val row: Map<String, Any?> = mapOf(
      NAME to "JoHN D, sMiTh",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$NAME",
        display = NAME,
        visible = Visible.TRUE,
        formula = lowerCaseFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to "John D, Smith",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `formula engine concats strings when the plus operator is used`() {
    val formula = "'Name: ' + \${name}"
    val row: Map<String, Any?> = mapOf(
      NAME to "John D, Smith",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:$NAME",
        display = NAME,
        visible = Visible.TRUE,
        formula = formula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to "Name: John D, Smith",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine concatenates strings and variables inside make_url formula`() {
    val makeUrlFormula = "make_url('https://prisoner-' + \${env} + '.digital.prison.service.justice.gov.uk/prisoner/' + '\${prison_number}',\${name},TRUE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:destination",
        display = "Destination",
        visible = Visible.TRUE,
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "<a href=\'https://prisoner-dev.digital.prison.service.justice.gov.uk/prisoner/${prisonNumber}\' class=\"govuk-link\" rel=\"noreferrer noopener\" target=\"_blank\">$name</a>",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields, "dev")
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine applies the make_url formula when the formula exists only in dataset schema fields`() {
    val makeUrlFormula = "make_url('https://prisoner-\${env}.digital.prison.service.justice.gov.uk/prisoner/\${prison_number}',\${name},TRUE)"
    val prisonNumber = "ABC123"
    val name = "LastName6, F"
    val row: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to prisonNumber,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val schemaFields = listOf(
      SchemaField(
        name = "\$ref:prison_number",
        type = ParameterType.String,
        display = "Prison Number",
        formula = makeUrlFormula,
      ),
    )
    val expectedRow: Map<String, Any> = mapOf(
      NAME to name,
      PRISON_NUMBER to "<a href=\'https://prisoner-test.digital.prison.service.justice.gov.uk/prisoner/${prisonNumber}\' class=\"govuk-link\" rel=\"noreferrer noopener\" target=\"_blank\">$name</a>",
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(datasetSchemaFields = schemaFields, env = "test")
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `Formula engine applies the make_internal_url formula when the formula exists only in dataset schema fields without params`() {
    val row = internalUrlRow()
    val schemaFields = listOf(
      SchemaField(
        name = "\$ref:prison_number",
        type = ParameterType.String,
        display = "Prison Number",
        formula = "make_internal_url('$HOST','report123','variant456','',\${name})",
      ),
    )
    val formulaEngine = FormulaEngine(datasetSchemaFields = schemaFields, env = "dev")
    val internalRequestId = UUID.nameUUIDFromBytes("report123/variant456".toByteArray())
    val expectedRow = row + (PRISON_NUMBER to "<a href='$EXPECTED_HOST/dpr/request-report/report/report123/variant456/internal/$internalRequestId/request' class=\"govuk-link\">LastName6, F</a>")
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }

  @Test
  fun `make_internal_url appends multiple params to the end of the link`() {
    val result = applyInternalUrl(
      "make_internal_url('$HOST','report123','variant456','filters.prison_number=\${prison_number}&filters.destination=\${destination}&sortColumn=name&sortedAsc=true',\${name})",
      internalUrlRow(),
    )
    val expectedParams = "?filters.prison_number=ABC123&filters.destination=Manchester&sortColumn=name&sortedAsc=true"
    val internalRequestId = UUID.nameUUIDFromBytes("report123/variant456$expectedParams".toByteArray())
    assertEquals(
      "<a href='$EXPECTED_HOST/dpr/request-report/report/report123/variant456/internal/$internalRequestId/request$expectedParams' class=\"govuk-link\">LastName6, F</a>",
      result,
    )
  }

  @Test
  fun `make_internal_url adds url encoded params from the row and from literals`() {
    val result = applyInternalUrl(
      "make_internal_url('$HOST','report123', 'variant456', 'filters.name=\${name}&filters.destination=\${destination}&filters.codes=A,B', \${prison_number})",
      internalUrlRow(destination = "A&B=C + (D)"),
    )
    assertThat(result).contains("/request?filters.name=LastName6%2C%20F&filters.destination=A%26B%3DC%20%2B%20%28D%29&filters.codes=A%2CB' ")
    assertThat(result).endsWith(">ABC123</a>")
  }

  @Test
  fun `make_internal_url generates the same internal request ID for the same target and a different one otherwise`() {
    val formula = "make_internal_url('$HOST','report123','variant456','filters.destination=\${destination}',\${name})"
    fun requestId(formula: String, destination: String) = applyInternalUrl(formula, internalUrlRow(destination = destination))
      .substringAfter("/internal/").substringBefore("/request")

    val id = requestId(formula, "Leeds")
    assertThat(requestId(formula, "Leeds")).isEqualTo(id)
    assertThat(requestId(formula, "Manchester")).isNotEqualTo(id)
    assertThat(requestId(formula.replace("variant456", "variant789"), "Leeds")).isNotEqualTo(id)
  }

  @Test
  fun `make_internal_url escapes HTML in the link text`() {
    val result = applyInternalUrl("make_internal_url('$HOST','report123','variant456','',\${destination})", internalUrlRow(destination = "<b>x</b>"))
    assertThat(result).endsWith(">&lt;b&gt;x&lt;/b&gt;</a>")
  }

  @Test
  fun `make_internal_url returns the original value in CSV mode`() {
    val row = internalUrlRow()
    val reportFields = listOf(internalUrlField("make_internal_url('$HOST','report123','variant456','',\${name})"))
    assertEquals(row, FormulaEngine(reportFields = reportFields, executionMode = CSV_EXPORT).applyFormulas(row))
  }

  @Test
  fun `make_internal_url fails when an argument is missing`() {
    assertThrows<IllegalArgumentException> {
      applyInternalUrl("make_internal_url('$HOST','report123','variant456',\${name})", internalUrlRow())
    }
    assertThrows<IllegalArgumentException> {
      applyInternalUrl("make_internal_url('report123','variant456','',\${name})", internalUrlRow())
    }
  }

  @ParameterizedTest
  @CsvSource(
    "https://digital-prison-reporting-mi-\${env}.hmpps.service.justice.gov.uk, dev, https://digital-prison-reporting-mi-dev.hmpps.service.justice.gov.uk",
    "https://digital-prison-reporting-mi-\${env}.hmpps.service.justice.gov.uk, , https://digital-prison-reporting-mi.hmpps.service.justice.gov.uk",
    "https://\${env}.reporting.hmpps.service.justice.gov.uk, preprod, https://preprod.reporting.hmpps.service.justice.gov.uk",
    "https://\${env}.reporting.hmpps.service.justice.gov.uk, , https://reporting.hmpps.service.justice.gov.uk",
    "https://reporting.hmpps.service.justice.gov.uk/, dev, https://reporting.hmpps.service.justice.gov.uk",
  )
  fun `make_internal_url replaces the env in the host the same way as make_url`(host: String, env: String?, expectedHost: String) {
    val reportFields = listOf(internalUrlField("make_internal_url('$host','report123','variant456','',\${name})"))
    val result = FormulaEngine(reportFields = reportFields, env = env).applyFormulas(internalUrlRow())[PRISON_NUMBER] as String
    assertThat(result).startsWith("<a href='$expectedHost/dpr/request-report/report/report123/variant456/internal/")
  }

  @Test
  fun `make_internal_url generates the same internal request ID in every environment`() {
    fun requestId(env: String?) = FormulaEngine(reportFields = listOf(internalUrlField("make_internal_url('$HOST','report123','variant456','',\${name})")), env = env)
      .applyFormulas(internalUrlRow())[PRISON_NUMBER].toString()
      .substringAfter("/internal/").substringBefore("/request")

    assertThat(requestId("dev")).isEqualTo(requestId(null))
  }

  private fun internalUrlRow(destination: String = "Manchester"): Map<String, Any?> = mapOf(
    NAME to "LastName6, F",
    PRISON_NUMBER to "ABC123",
    DESTINATION to destination,
    DESTINATION_CODE to "MNCH",
  )

  private fun internalUrlField(formula: String) = ReportField(
    name = "\$ref:$PRISON_NUMBER",
    display = "Prison Number",
    visible = Visible.TRUE,
    formula = formula,
  )

  private fun applyInternalUrl(formula: String, row: Map<String, Any?>): String = FormulaEngine(reportFields = listOf(internalUrlField(formula)), env = "dev").applyFormulas(row)[PRISON_NUMBER] as String

  private fun testFormatNumber(formula: String, input: Number, expectedOutput: String) {
    val formatNumFormula = "format_number(\${money}, '$formula')"
    val name = "LastName6, F"
    val row: Map<String, Any?> = mapOf(
      NAME to name,
      MONEY to input,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val reportFields = listOf(
      ReportField(
        name = "\$ref:money",
        display = "Money",
        visible = Visible.TRUE,
        formula = formatNumFormula,
      ),
    )
    val expectedRow: Map<String, Any?> = mapOf(
      NAME to name,
      MONEY to expectedOutput,
      DESTINATION to "Manchester",
      DESTINATION_CODE to "MNCH",
    )
    val formulaEngine = FormulaEngine(reportFields)
    assertEquals(expectedRow, formulaEngine.applyFormulas(row))
  }
}

package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service

import org.springframework.web.util.HtmlUtils
import org.springframework.web.util.UriUtils
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.IdentifiedHelper
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ReportField
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.SchemaField
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.*
import kotlin.text.split

class FormulaEngine(
  private val reportFields: List<ReportField>? = null,
  private val env: String? = null,
  private val identifiedHelper: IdentifiedHelper = IdentifiedHelper(),
  private val executionMode: FormulaExecutionMode? = FormulaExecutionMode.STANDARD,
  val datasetSchemaFields: List<SchemaField>? = null,
) {

  enum class FormulaExecutionMode {
    STANDARD,
    CSV_EXPORT,
  }

  companion object {
    const val MAKE_URL_FORMULA_PREFIX = "make_url("
    const val FORMAT_DATE_FORMULA_PREFIX = "format_date("
    const val FORMAT_NUMBER_FORMULA_PREFIX = "format_number("
    const val DEFAULT_VALUE_FORMULA_PREFIX = "default_value("
    const val LOWER_FORMULA_PREFIX = "lower("
    const val UPPER_FORMULA_PREFIX = "upper("
    const val WORDCAP_FORMULA_PREFIX = "wordcap("
    const val PROPER_FORMULA_PREFIX = "proper("
    const val MAKE_INTERNAL_URL_FORMULA_PREFIX = "make_internal_url("
    private val PLACEHOLDER_REGEX = Regex("""\$\{([^}]+)\}""")
    private val ENV_REGEX_FOR_PROD = Regex("""-\$\{env\}|\$\{env\}\.""")
    private val COMMA_OUTSIDE_QUOTES_REGEX = Regex(""",(?=(?:[^']*'[^']*')*[^']*$)""")

    fun isHtmlFormula(formula: String?): Boolean = formula != null &&
      (formula.startsWith(MAKE_URL_FORMULA_PREFIX) || formula.startsWith(MAKE_INTERNAL_URL_FORMULA_PREFIX))
  }

  fun applyFormulas(row: Map<String, Any?>): Map<String, Any?> = row.entries.associate { e ->
    e.key to constructValueWithFormulaInterpolationIfNeeded(e, row)
  }

  private fun constructValueWithFormulaInterpolationIfNeeded(
    e: Map.Entry<String, Any?>,
    row: Map<String, Any?>,
  ) = (
    findFormula(e.key)
      ?.let {
        interpolate(formula = it, row)
      } ?: e.value
    )

  private fun findFormula(columnName: String): String? = identifiedHelper.findOrNull(reportFields, columnName)?.formula?.ifEmpty { return null }
    ?: identifiedHelper.findOrNull(datasetSchemaFields, columnName)?. formula?.ifEmpty { return null }

  private fun interpolate(formula: String, row: Map<String, Any?>): String? = when {
    formula.startsWith(MAKE_URL_FORMULA_PREFIX) && executionMode == FormulaExecutionMode.STANDARD -> interpolateUrlFormula(formula, row)
    formula.startsWith(MAKE_INTERNAL_URL_FORMULA_PREFIX) && executionMode == FormulaExecutionMode.STANDARD -> interpolateInternalUrlFormula(formula, row)
    isHtmlFormula(formula) && executionMode == FormulaExecutionMode.CSV_EXPORT -> null
    formula.startsWith(FORMAT_DATE_FORMULA_PREFIX) -> interpolateFormatDateFormula(formula, row)
    formula.startsWith(FORMAT_NUMBER_FORMULA_PREFIX) -> interpolateFormatNumberFormula(formula, row)
    formula.startsWith(DEFAULT_VALUE_FORMULA_PREFIX) -> interpolateDefaultValueFormula(formula, row)
    formula.startsWith(LOWER_FORMULA_PREFIX) -> interpolateLowerFormula(formula, row)
    formula.startsWith(UPPER_FORMULA_PREFIX) -> interpolateUpperFormula(formula, row)
    formula.startsWith(WORDCAP_FORMULA_PREFIX) -> interpolateWordcapFormula(formula, row)
    formula.startsWith(PROPER_FORMULA_PREFIX) -> interpolateProperFormula(formula, row)
    else -> interpolateStandardFormula(formula, row)
  }

  private fun interpolateFormatDateFormula(formula: String, row: Map<String, Any?>): String {
    val (dateColumnNamePlaceholder, datePatternPlaceholder) = formula.substring(FORMAT_DATE_FORMULA_PREFIX.length, formula.indexOf(")"))
      .split(",")
    val dateColumnName = dateColumnNamePlaceholder.removeSurrounding(prefix = "\${", suffix = "}")
    val date = row[dateColumnName] ?: return ""
    return when (date) {
      is LocalDate -> date.format(DateTimeFormatter.ofPattern(removeQuotes(datePatternPlaceholder.trim())))
      is LocalDateTime -> date.format(DateTimeFormatter.ofPattern(removeQuotes(datePatternPlaceholder.trim())))
      is Date -> SimpleDateFormat(removeQuotes(datePatternPlaceholder.trim())).format(date)
      else -> throw IllegalArgumentException("Could not parse date: $date, of type ${date::class}")
    }
  }

  private fun interpolateFormatNumberFormula(formula: String, row: Map<String, Any?>): String {
    val (numColumnNamePlaceholder, numPatternPlaceholder) = formula.substring(FORMAT_NUMBER_FORMULA_PREFIX.length, formula.indexOf(")"))
      .split(",", limit = 2)
    val numColumnName = numColumnNamePlaceholder.removeSurrounding(prefix = "\${", suffix = "}")
    val number = row[numColumnName] ?: return ""
    return when (number) {
      is Number -> DecimalFormat(removeQuotes(numPatternPlaceholder.trim())).format(number)
      else -> throw IllegalArgumentException("Could not parse number: $number, of type ${number::class}")
    }
  }

  private fun removeQuotes(dateFormat: String) = dateFormat.removeSurrounding("'", "'").removeSurrounding("\"", "\"")

  private fun interpolateStandardFormula(formula: String, row: Map<String, Any?>): String {
    val sb = StringBuilder(formula)
    row.keys.forEach {
      sb.replace(
        0,
        sb.length,
        sb.toString()
          .replace("\${$it}", row.getOrElse(it) { "" }.toString()),
      )
    }
    return interpolatePlusSignConcat(sb.toString())
  }

  private fun interpolatePlusSignConcat(s: String): String = s.split('+').joinToString("") { it.trim().trim('\'') }

  private fun interpolateUrlFormula(formula: String, row: Map<String, Any?>): String {
    val interpolatedEnv = interpolateEnv(formula)
    val (hrefPlaceholder, linkTextPlaceholder, newTab) = interpolatedEnv.substring(MAKE_URL_FORMULA_PREFIX.length, interpolatedEnv.indexOf(")"))
      .split(",")
    val href = interpolateStandardFormula(hrefPlaceholder, row)
    val linkText = interpolateStandardFormula(linkTextPlaceholder, row)
    return """<a href='$href' class="govuk-link" ${if (newTab.uppercase() == "TRUE") "rel=\"noreferrer noopener\" target=\"_blank\"" else ""}>$linkText</a>"""
  }

  // The env is replaced with the URL_ENV_SUFFIX value. When it is not set (prod), "-${env}" and "${env}." are removed instead.
  private fun interpolateEnv(template: String): String = env?.let { template.replace("\${env}", it) } ?: template.replace(ENV_REGEX_FOR_PROD, "")

  // make_internal_url('https://host-${env}.justice.gov.uk','reportId','variantId','filters.field1=${column1}&filters.field2=value',${linkText})
  private fun interpolateInternalUrlFormula(formula: String, row: Map<String, Any?>): String {
    val arguments = formula.substring(MAKE_INTERNAL_URL_FORMULA_PREFIX.length, formula.lastIndexOf(")"))
      .split(COMMA_OUTSIDE_QUOTES_REGEX)
      .map { removeQuotes(it.trim()) }
    require(arguments.size == 5) { "make_internal_url expects 5 arguments (host, reportId, variantId, params, linkText) but got ${arguments.size}: $formula" }
    val (hostTemplate, reportIdTemplate, variantIdTemplate, paramsTemplate, linkTextTemplate) = arguments

    val host = interpolateEnv(hostTemplate).trimEnd('/')

    val reportId = urlEncode(replacePlaceholders(reportIdTemplate, row))
    val variantId = urlEncode(replacePlaceholders(variantIdTemplate, row))
    val queryString = buildQueryString(paramsTemplate, row)
    // Derived from the link target so that the same link always has the same ID, which the UI uses to find a previously requested report.
    // The host is left out so the ID is the same in every environment.
    val internalRequestId = UUID.nameUUIDFromBytes("$reportId/$variantId$queryString".toByteArray())
    val href = "$host/dpr/request-report/report/$reportId/$variantId/internal/$internalRequestId/request$queryString"
    val linkText = HtmlUtils.htmlEscape(replacePlaceholders(linkTextTemplate, row))
    return """<a href='$href' class="govuk-link">$linkText</a>"""
  }

  // The template is split before the row values are substituted, so values containing & or = cannot alter the parameters.
  private fun buildQueryString(paramsTemplate: String, row: Map<String, Any?>): String = paramsTemplate
    .split("&")
    .filter { it.isNotBlank() }
    .joinToString("&") {
      val name = it.substringBefore("=").trim()
      val value = it.substringAfter("=", "")
      "${urlEncode(name)}=${urlEncode(replacePlaceholders(value, row))}"
    }
    .let { if (it.isEmpty()) "" else "?$it" }

  private fun replacePlaceholders(template: String, row: Map<String, Any?>): String = PLACEHOLDER_REGEX.replace(template) { row[it.groupValues[1]]?.toString() ?: "" }

  private fun urlEncode(value: String): String = UriUtils.encode(value, Charsets.UTF_8)

  private fun interpolateDefaultValueFormula(formula: String, row: Map<String, Any?>): String {
    val (parameterToCheck, defaultValue) = formula.substring(DEFAULT_VALUE_FORMULA_PREFIX.length, formula.indexOf(")"))
      .split(",")
    val interpolatedValue = interpolateStandardFormula(parameterToCheck, row)
    return interpolatedValue.ifBlank { defaultValue.removeSurrounding("\'", "\'") }
  }

  private fun interpolateLowerFormula(formula: String, row: Map<String, Any?>): String {
    val originalCase = formula.substring(LOWER_FORMULA_PREFIX.length, formula.indexOf(")"))
    return interpolateStandardFormula(originalCase, row).lowercase()
  }

  private fun interpolateUpperFormula(formula: String, row: Map<String, Any?>): String {
    val originalCase = formula.substring(UPPER_FORMULA_PREFIX.length, formula.indexOf(")"))
    return interpolateStandardFormula(originalCase, row).uppercase()
  }

  private fun interpolateWordcapFormula(formula: String, row: Map<String, Any?>): String {
    val originalCase = formula.substring(WORDCAP_FORMULA_PREFIX.length, formula.indexOf(")"))
    return applyProperAndWordCapCase(originalCase, row)
  }

  private fun interpolateProperFormula(formula: String, row: Map<String, Any?>): String {
    val originalCase = formula.substring(PROPER_FORMULA_PREFIX.length, formula.indexOf(")"))
    return applyProperAndWordCapCase(originalCase, row)
  }

  private fun applyProperAndWordCapCase(
    originalCase: String,
    row: Map<String, Any?>,
  ): String = interpolateStandardFormula(originalCase, row).split(" ").joinToString(" ") { it.lowercase().replaceFirstChar { s -> s.uppercase() } }
}

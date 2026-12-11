package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data

import org.apache.commons.lang3.time.StopWatch
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Service
import software.amazon.awssdk.services.redshiftdata.RedshiftDataClient
import software.amazon.awssdk.services.redshiftdata.model.CancelStatementRequest
import software.amazon.awssdk.services.redshiftdata.model.DescribeStatementRequest
import software.amazon.awssdk.services.redshiftdata.model.ExecuteStatementRequest
import software.amazon.awssdk.services.redshiftdata.model.ExecuteStatementResponse
import software.amazon.awssdk.services.redshiftdata.model.ResourceNotFoundException
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.config.RedshiftClientFactory
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.context.ExecutionContext
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.ConfiguredApiRepository.Filter
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Dataset
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Datasource
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.MultiphaseQuery
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ReportFilter
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.ReportSummary
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementCancellationResponse
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementExecutionResponse
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementExecutionStatus
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.exception.ExecutionStatementNotFound
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service.TableIdGenerator
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service.model.Prompt

@Service
@ConditionalOnBean(RedshiftDataClient::class)
class RedshiftDataApiRepository(
  val redshiftDataClient: RedshiftDataClient,
  private val tableIdGenerator: TableIdGenerator,
  private val identifiedHelper: IdentifiedHelper,
  private val redShiftSummaryTableHelper: RedShiftSummaryTableHelper,
  private val redshiftClientFactory: RedshiftClientFactory,
  @Value("\${dpr.lib.redshiftdataapi.database:db}") private val redshiftDataApiDb: String,
  @Value("\${dpr.lib.redshiftdataapi.clusterid:clusterId}") private val redshiftDataApiClusterId: String,
  @Value("\${dpr.lib.redshiftdataapi.secretarn:arn}") private val redshiftDataApiSecretArn: String,
  @Value("\${dpr.lib.redshiftdataapi.s3location:#{'dpr-working-development/reports'}}")
  private val s3location: String = "dpr-working-development/reports",
  @Value("\${dpr.lib.redshiftdataapi.externalschema:#{'reports'}}")
  private val externalSchema: String = "reports",
) : AthenaAndRedshiftCommonRepository(externalSchema) {
  override fun executeQueryAsync(
    filters: List<ConfiguredApiRepository.Filter>,
    sortColumn: String?,
    sortedAsc: Boolean,
    policyEngineResult: String,
    dynamicFilterFieldId: Set<String>?,
    prompts: List<Prompt>?,
    executionContext: ExecutionContext,
    query: List<MultiphaseQuery>,
    reportFilter: ReportFilter?,
    datasource: Datasource,
    reportSummaries: List<ReportSummary>?,
    allDatasets: List<Dataset>,
    productDefinitionId: String,
    productDefinitionName: String,
    reportOrDashboardId: String,
    reportOrDashboardName: String,
    preGeneratedDatasetTableId: String?,
    allDatasources: List<Datasource>?,
  ): StatementExecutionResponse {
    val tableId = tableIdGenerator.generateNewExternalTableId()
    val generateSql = """
          /* QUERY_INFO|||$productDefinitionId|||$productDefinitionName|||${datasource.name}|||${datasource.database}|||${datasource.catalog}|||$reportOrDashboardId|||$reportOrDashboardName|||${executionContext.hasProbationDatasources}|||NORMAL|||END */
          CREATE EXTERNAL TABLE $externalSchema.$tableId 
          STORED AS parquet 
          LOCATION 's3://$s3location/$tableId/' 
          AS ( 
          ${
      buildFinalQuery(
        datasetQuery = checkAndBuildDatasetQuery(query.first().query, preGeneratedDatasetTableId),
        reportQuery = buildReportQuery(reportFilter),
        policiesQuery = buildPolicyQuery(policyEngineResult, determinePreviousCteName(reportFilter)),
        filtersQuery = buildFiltersQuery(filters),
        selectFromFinalStageQuery = buildFinalStageQuery(dynamicFilterFieldId, sortColumn, sortedAsc),
      )
    }
          );
          ${buildSummaryQueries(tableId, reportSummaries, allDatasets, executionContext)}
    """.trimIndent()

    return executeQueryAsync(datasource, tableId, generateSql, executionContext)
  }

  override fun executeQueryAsync(
    datasource: Datasource,
    tableId: String,
    query: String,
  ): StatementExecutionResponse = throw UnsupportedOperationException("executeQueryAsync without executionContext is not supported for RedshiftDataApiRepository")

  override fun executeQueryAsync(
    datasource: Datasource,
    tableId: String,
    query: String,
    executionContext: ExecutionContext,
  ): StatementExecutionResponse {
    val statementRequest = ExecuteStatementRequest.builder()
      .clusterIdentifier(redshiftDataApiClusterId)
      .database(redshiftDataApiDb)
      .secretArn(redshiftDataApiSecretArn)
      .sql(query)
      .build()
    log.debug("Full async query: {}", query)
    var usingTemporaryClient = false
    val redshiftClient = try {
      val client = redshiftClientFactory.createRedshiftClient(executionContext)
      usingTemporaryClient = true
      client
    } catch (e: Throwable) {
      log.error("Error creating dynamic redshift client for RedshiftDataApiRepository", e)
      redshiftDataClient
    }
    val response: ExecuteStatementResponse = redshiftClient.executeStatement(statementRequest)

    log.debug("Execution ID: {}", response.id())
    log.debug("External table ID: {}", tableId)
    val statementResponse = StatementExecutionResponse(tableId, response.id())
    // If we don't use this as a check, we'll close the singleton redshiftDataClient
    if (usingTemporaryClient) {
      redshiftDataClient.close()
    }
    return statementResponse
  }

  override fun getStatementStatus(statementId: String): StatementExecutionStatus {
    val statementRequest = DescribeStatementRequest.builder()
      .id(statementId)
      .build()
    try {
      val describeStatementResponse = redshiftDataClient.describeStatement(statementRequest)
      return StatementExecutionStatus(
        status = describeStatementResponse.statusAsString(),
        duration = describeStatementResponse.duration(),
        resultRows = describeStatementResponse.resultRows(),
        resultSize = describeStatementResponse.resultSize(),
        error = describeStatementResponse.error(),
      )
    } catch (e: ResourceNotFoundException) {
      throw ExecutionStatementNotFound(statementId, e.message)
    }
  }

  override fun cancelStatementExecution(statementId: String): StatementCancellationResponse {
    val cancelStatementRequest = CancelStatementRequest.builder()
      .id(statementId)
      .build()
    val cancelStatementResponse = redshiftDataClient.cancelStatement(cancelStatementRequest)
    return StatementCancellationResponse(cancelStatementResponse.status())
  }

  fun buildSummaryQueries(
    tableId: String,
    reportSummaries: List<ReportSummary>?,
    allDatasets: List<Dataset>,
    executionContext: ExecutionContext,
  ): String = reportSummaries?.joinToString(" ") {
    val query = identifiedHelper.findOrFail(allDatasets, it.dataset).query.first().query

    redShiftSummaryTableHelper.buildSummaryQuery(
      query,
      tableId,
      it.id,
      executionContext,
    )
  } ?: ""

  fun getFullExternalTableResult(
    tableId: String,
    summarySort: String,
    sortedAsc: Boolean?,
    jdbcTemplate: NamedParameterJdbcTemplate = populateNamedParameterJdbcTemplate(),
  ): List<Map<String, Any?>> {
    val stopwatch = StopWatch.createStarted()
    val sortDirection = if (sortedAsc == false) "DESC" else "ASC"
    var summarySortOrder = ""
    summarySort.isNotBlank().let { if (it) summarySortOrder = "ORDER BY $summarySort $sortDirection" }

    val result = jdbcTemplate
      .queryForList(
        "SELECT * FROM $externalSchema.$tableId $summarySortOrder;",
        MapSqlParameterSource(),
      )
      .map {
        transformTimestampToLocalDateTime(it)
      }
    stopwatch.stop()
    log.debug("Query Execution time in ms: {}", stopwatch.time)
    return result
  }

  fun count(
    tableId: String,
    filters: List<ConfiguredApiRepository.Filter> = emptyList(),
    jdbcTemplate: NamedParameterJdbcTemplate = populateNamedParameterJdbcTemplate(),
  ): Long {
    val whereClause = buildFiltersWhereClause(filters)
    return jdbcTemplate.queryForList(
      "SELECT COUNT(1) as total FROM $externalSchema.$tableId WHERE $whereClause;",
      MapSqlParameterSource(),
    ).first().get("total") as Long
  }

  private fun checkAndBuildDatasetQuery(query: String, generatedTableId: String?): String = generatedTableId?.let { tableId ->
    """WITH $DATASET_ AS (SELECT * FROM $externalSchema.$tableId)"""
  } ?: buildDatasetQuery(query)
}

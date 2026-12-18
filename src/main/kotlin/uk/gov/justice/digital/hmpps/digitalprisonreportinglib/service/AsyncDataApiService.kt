package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service

import jakarta.validation.ValidationException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.stereotype.Service
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.auditing.AuditAction
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.auditing.AuditService
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.context.ExecutionContext
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.controller.model.Count
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.controller.model.DashboardExecutionResults
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.controller.model.ReportExecutionResults
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.controller.model.ResultTableExpiryState
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.AthenaAndRedshiftCommonRepository
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.AthenaApiRepository
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.ConfiguredApiRepository
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.IdentifiedHelper
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.ProductDefinitionRepository
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.RedshiftDataApiRepository
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.Dataset
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.MultiphaseQuery
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.SchemaField
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.SingleReportProductDefinition
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementCancellationResponse
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementExecutionResponse
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.data.model.redshiftdata.StatementExecutionStatus
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.datatransformation.DataTransformationService
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.exception.TableExpiredException
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.service.model.AsyncDownloadContext
import java.io.Writer

@Service
@ConditionalOnBean(value = [RedshiftDataApiRepository::class, AthenaApiRepository::class])
class AsyncDataApiService(
  productDefinitionRepository: ProductDefinitionRepository,
  val configuredApiRepository: ConfiguredApiRepository,
  val redshiftDataApiRepository: RedshiftDataApiRepository,
  val athenaApiRepository: AthenaApiRepository,
  val tableIdGenerator: TableIdGenerator,
  identifiedHelper: IdentifiedHelper,
  productDefinitionTokenPolicyChecker: ProductDefinitionTokenPolicyChecker,
  val s3ApiService: S3ApiService,
  val auditService: AuditService,
  val dataTransformationService: DataTransformationService,
  @Value(URL_ENV_SUFFIX_ENV_VAR) env: String? = null,
  @Value("\${dpr.lib.redshiftdataapi.externalschema:#{'reports'}}")
  private val externalSchema: String = "reports",
) : CommonDataApiService(
  identifiedHelper = identifiedHelper,
  productDefinitionRepository = productDefinitionRepository,
  productDefinitionTokenPolicyChecker = productDefinitionTokenPolicyChecker,
  env = env,
) {

  companion object {
    const val INVALID_FILTERS_MESSAGE = "Invalid filters provided."
    const val INVALID_STATIC_OPTIONS_MESSAGE = "Invalid static options provided."
    const val INVALID_DYNAMIC_OPTIONS_MESSAGE = "Invalid dynamic options length provided."
    const val INVALID_DYNAMIC_FILTER_MESSAGE = "Error. This filter is not a dynamic filter."
    const val MISSING_MANDATORY_FILTER_MESSAGE = "Mandatory filter value not provided:"
    const val FILTER_VALUE_DOES_NOT_MATCH_PATTERN_MESSAGE = "Filter value does not match pattern:"
    const val DATAMART = "datamart"
    private val log = LoggerFactory.getLogger(this::class.java)
  }

  private val datasourceNameToRepo: Map<String, AthenaAndRedshiftCommonRepository>
    get() = mapOf(
      DATAMART to redshiftDataApiRepository,
    )

  fun validateAndExecuteStatementAsync(
    reportId: String,
    reportVariantId: String,
    filters: Map<String, String>,
    executionContext: ExecutionContext,
    sortColumn: String?,
    sortedAsc: Boolean?,
    reportFieldId: Set<String>? = null,
    prefix: String? = null,
  ): StatementExecutionResponse {
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(
      reportId,
      reportVariantId,
    )
    checkAuth(productDefinition, executionContext)
    val dynamicFilter = buildAndValidateDynamicFilter(reportFieldId?.first(), prefix, productDefinition)
    val policyEngine = PolicyEngine(productDefinition.policy, executionContext)
    val (promptsMap, filtersOnly) = partitionToPromptsAndFilters(
      filters,
      extractParameters(productDefinition.reportDataset),
    )
    val preGeneratedTableId = checkForScheduledDataset(productDefinition)
    val (sortColumn, computedSortedAsc) = sortColumnFromQueryOrGetDefault(productDefinition, sortColumn, sortedAsc)
    return getRepo(productDefinition.datasource.name)
      .executeQueryAsync(
        filters = validateAndMapFilters(productDefinition, toMap(filtersOnly), false) + dynamicFilter,
        sortColumn,
        computedSortedAsc,
        policyEngineResult = policyEngine.execute(),
        dynamicFilterFieldId = reportFieldId,
        prompts = buildPrompts(
          productDefinition.reportDataset.query,
          promptsMap,
          productDefinition.reportDataset.parameters,
        ),
        executionContext = executionContext,
        query = productDefinition.reportDataset.query,
        reportFilter = productDefinition.report.filter,
        datasource = productDefinition.datasource,
        reportSummaries = productDefinition.report.summary,
        allDatasets = productDefinition.allDatasets,
        productDefinitionId = productDefinition.id,
        productDefinitionName = productDefinition.name,
        reportOrDashboardId = productDefinition.report.id,
        reportOrDashboardName = productDefinition.report.name,
        preGeneratedDatasetTableId = preGeneratedTableId,
        allDatasources = productDefinition.allDatasources,
      )
  }

  fun validateAndExecuteStatementAsync(
    reportId: String,
    dashboardId: String,
    filters: Map<String, String>,
    executionContext: ExecutionContext,
  ): StatementExecutionResponse {
    val productDefinition = productDefinitionRepository.getSingleDashboardProductDefinition(
      definitionId = reportId,
      dashboardId = dashboardId,
    )
    checkAuth(productDefinition, executionContext)
    val policyEngine = PolicyEngine(productDefinition.policy, executionContext)
    val (promptsMap, filtersOnly) = partitionToPromptsAndFilters(
      filters,
      extractParameters(productDefinition.dashboardDataset),
    )
    log.debug("All filters from user are: {}", filters)
    log.debug("Prompts are: {}", promptsMap)
    log.debug("Filters only are: {}", filtersOnly)
    return getRepo(productDefinition.datasource.name)
      .executeQueryAsync(
        filters = validateAndMapFilters(productDefinition, toMap(filtersOnly), false),
        sortedAsc = true,
        policyEngineResult = policyEngine.execute(),
        prompts = buildPrompts(
          productDefinition.dashboardDataset.query,
          promptsMap,
          productDefinition.dashboardDataset.parameters,
        ),
        executionContext = executionContext,
        query = productDefinition.dashboardDataset.query,
        reportFilter = productDefinition.dashboard.filter,
        datasource = productDefinition.datasource,
        allDatasets = productDefinition.allDatasets,
        productDefinitionId = productDefinition.id,
        productDefinitionName = productDefinition.name,
        reportOrDashboardId = productDefinition.dashboard.id,
        reportOrDashboardName = productDefinition.dashboard.name,
        allDatasources = productDefinition.allDatasources,
      )
  }

  fun getStatementStatus(statementId: String, reportId: String, reportVariantId: String, executionContext: ExecutionContext): StatementExecutionStatus {
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(reportId, reportVariantId)
    checkAuth(productDefinition, executionContext)
    return getStatementExecutionStatus(
      productDefinition.reportDataset.query,
      productDefinition.datasource.name,
      statementId,
    )
  }

  fun getDashboardStatementStatus(statementId: String, productDefinitionId: String, dashboardId: String, executionContext: ExecutionContext): StatementExecutionStatus {
    val productDefinition = productDefinitionRepository.getSingleDashboardProductDefinition(productDefinitionId, dashboardId)
    checkAuth(productDefinition, executionContext)
    return getStatementExecutionStatus(
      productDefinition.dashboardDataset.query,
      productDefinition.datasource.name,
      statementId,
    )
  }

  fun prepareAsyncDownloadContext(
    reportId: String,
    reportVariantId: String,
    filters: Map<String, String>,
    executionContext: ExecutionContext,
    selectedColumns: List<String>?,
    sortColumn: String?,
    sortedAsc: Boolean?,
  ): Pair<AsyncDownloadContext, SingleReportProductDefinition> {
    val context = buildCoreDownloadContext(
      reportId = reportId,
      reportVariantId = reportVariantId,
      filters = filters,
      selectedColumns = selectedColumns,
      sortColumn = sortColumn,
      sortedAsc = sortedAsc,
      executionContext = executionContext,
    )
    return Pair(AsyncDownloadContext(context.first), context.second)
  }

  fun download(
    rowWriter: ReportRowWriter,
    tableId: String,
    asyncDownloadContext: AsyncDownloadContext,
  ) {
    redshiftDataApiRepository.streamExternalTableResult(
      tableId = tableId,
      filters = asyncDownloadContext.validatedFilters,
      sortedAsc = asyncDownloadContext.sortedAsc,
      sortColumn = asyncDownloadContext.sortColumn,
      rowConsumer = populateRowConsumer(asyncDownloadContext, rowWriter),
    )
  }

  @Deprecated(
    "Use download() with an explicit ReportRowWriter so the caller chooses the format.",
    ReplaceWith("download(CsvRowWriter(writer), tableId, asyncDownloadContext)"),
  )
  fun downloadCsv(
    writer: Writer,
    tableId: String,
    asyncDownloadContext: AsyncDownloadContext,
  ) {
    download(CsvRowWriter(writer), tableId, asyncDownloadContext)
    writer.flush()
  }

  fun getStatementResult(
    tableId: String,
    reportId: String,
    reportVariantId: String,
    selectedPage: Long,
    pageSize: Long,
    filters: Map<String, String>,
    executionContext: ExecutionContext,
    sortedAsc: Boolean?,
    sortColumn: String? = null,
  ): ReportExecutionResults {
    auditService.publishAttempt(AuditAction.DATA, executionContext)
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(reportId, reportVariantId)

    return auditService.runAuditableAction(
      AuditAction.DATA,
      executionContext = executionContext.withReportDetails(productDefinition),
    ) {
      checkAuth(productDefinition, executionContext)
      val formulaEngine =
        FormulaEngine(productDefinition.report.specification?.field ?: emptyList(), env, identifiedHelper)
      val (sortColumn, computedSortedAsc) = sortColumnFromQueryOrGetDefault(
        productDefinition,
        sortColumn,
        sortedAsc,
      )
      formatColumnsAndApplyFormulas(
        redshiftDataApiRepository.getPaginatedExternalTableResult(
          tableId,
          selectedPage,
          pageSize,
          validateAndMapFilters(productDefinition, filters, true),
          sortedAsc = computedSortedAsc,
          sortColumn = sortColumn,
        ),
        productDefinition.reportDataset.schema.field,
        formulaEngine,
      ).let {
        dataTransformationService.transformResults(it, productDefinition, executionContext)
      }
    }
  }

  fun getDashboardStatementResult(
    tableId: String,
    reportId: String,
    dashboardId: String,
    selectedPage: Long,
    pageSize: Long? = null,
    filters: Map<String, String>,
    executionContext: ExecutionContext,
  ): DashboardExecutionResults {
    auditService.publishAttempt(AuditAction.DATA, executionContext)
    val productDefinition = productDefinitionRepository.getSingleDashboardProductDefinition(reportId, dashboardId)
    return auditService.runAuditableAction(
      AuditAction.DATA,
      executionContext = executionContext.withDashboardDetails(productDefinition),
    ) {
      checkAuth(productDefinition, executionContext)
      val formulaEngine = FormulaEngine(
        datasetSchemaFields = productDefinition.dashboardDataset.schema.field,
        env = env,
        identifiedHelper = identifiedHelper,
      )
      redshiftDataApiRepository.getDashboardPaginatedExternalTableResult(
        tableId = tableId,
        selectedPage = selectedPage,
        pageSize = pageSize,
        filters = validateAndMapFilters(productDefinition, filters, true),
      )
        .map { row ->
          formatColumnNamesToSourceFieldNamesCasing(
            row,
            productDefinition.dashboardDataset.schema.field.map(SchemaField::name),
          )
        }
        .map(formulaEngine::applyFormulas)
        .map { row -> toMetricData(row) }
        .let {
          dataTransformationService.transformResults(it, productDefinition, executionContext)
        }
    }
  }

  fun getSummaryResult(
    tableId: String,
    summaryId: String,
    reportId: String,
    reportVariantId: String,
    filters: Map<String, String>,
    sortColumn: String?,
    sortedAsc: Boolean?,
    executionContext: ExecutionContext,
  ): ReportExecutionResults {
    auditService.publishAttempt(AuditAction.DATA, executionContext)
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(reportId, reportVariantId)

    return auditService.runAuditableAction(
      executionContext = executionContext.withReportDetails(productDefinition),
      auditAction = AuditAction.DATA,
    ) {
      checkAuth(productDefinition, executionContext)
      val summary = productDefinition.report.summary?.find { it.id == summaryId }
        ?: throw ValidationException("Invalid summary ID: $summaryId")

      val dataset = identifiedHelper.findOrFail(productDefinition.allDatasets, summary.dataset)
      val tableSummaryId = tableIdGenerator.getTableSummaryId(tableId, summaryId)

      val results = checkDataExistsAndFetch(
        tableSummaryId,
        tableId,
        summaryId,
        dataset,
        productDefinition,
        executionContext,
        sortColumn,
        sortedAsc,
      )

      ReportExecutionResults(
        results.policyBasedDataChanges,
        results.data.map {
          formatColumnNamesToSourceFieldNamesCasing(it, dataset.schema.field.map(SchemaField::name))
        },
      )
    }
  }

  // Request data from the summary table.
  // If it doesn't exist, create it (waiting for creation to complete).
  // TODO: When looking at the interactive journey, we will need to figure out how to re-request the summaries when the filters have changed.
  fun checkDataExistsAndFetch(tableSummaryId: String, tableId: String, summaryId: String, dataset: Dataset, productDefinition: SingleReportProductDefinition, executionContext: ExecutionContext, sortColumn: String?, sortedAsc: Boolean?): ReportExecutionResults {
    val tableExists = !redshiftDataApiRepository.isTableMissing(tableSummaryId)
    val s3DataExists = s3ApiService.doesPrefixExist(tableSummaryId)
    val summarySort = validateSummarySort(sortColumn, dataset)
    log.debug("Redshift table exists: $tableExists")
    log.debug("S3 data exists: $s3DataExists")
    log.debug("SummarySort values: $summarySort")
    if (tableExists && s3DataExists) {
      return redshiftDataApiRepository.getFullExternalTableResult(tableSummaryId, summarySort, sortedAsc).let {
        dataTransformationService.transformResults(it, productDefinition, executionContext)
      }
    } else if (!tableExists && !s3DataExists) {
      configuredApiRepository.createSummaryTable(tableId, summaryId, dataset.query.first().query, productDefinition.datasource.name, executionContext)
      // Might need a small delay here as reading straight after creation might fail
      return redshiftDataApiRepository.getFullExternalTableResult(tableSummaryId, summarySort, sortedAsc).let {
        dataTransformationService.transformResults(it, productDefinition, executionContext)
      }
    } else {
      try {
        // We cannot ensure total alignment of both the Redshift table and S3 data having completed their deletion before we check if one or the other is missing.
        // If either of them is missing, it should be treated as a normal state of the table missing.
        // The only way to ensure this is by trying to retrieve the table and catch the corresponding exceptions.
        // We  get here because the summary table creation is happening as part of this GET and because the cleanup for the tables and S3 happen independently
        // We will refactor this code so that summary tables get created, like redshift, as part of the main report generation.
        log.warn("Summary table is in an expired state.")
        // Cause a failure to log the exact reason of the failure.
        return redshiftDataApiRepository.getFullExternalTableResult(tableSummaryId, summarySort, sortedAsc).let {
          dataTransformationService.transformResults(it, productDefinition, executionContext)
        }
      } catch (e: Exception) {
        // Log what the actual error is when trying to retrieve the result in each case i.e. redshift table missing or S3 data missing
        log.warn("Summary table {} has expired and cannot be retrieved", tableSummaryId, e)
        throw TableExpiredException(tableSummaryId, externalSchema)
      }
    }
  }

  protected fun validateSummarySort(
    sortColumn: String?,
    dataset: Dataset,
  ): String = if (sortColumn.isNullOrBlank()) {
    ""
  } else {
    sortColumn
      .split(",")
      .map { it.trim() }
      .map { findSortColumn(it, dataset) }
      .joinToString(",")
  }

  fun cancelStatementExecution(statementId: String, reportId: String, reportVariantId: String, executionContext: ExecutionContext): StatementCancellationResponse {
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(reportId, reportVariantId)
    checkAuth(productDefinition, executionContext)
    return getRepo(productDefinition.datasource.name).cancelStatementExecution(statementId)
  }

  fun cancelDashboardStatementExecution(statementId: String, definitionId: String, dashboardId: String, executionContext: ExecutionContext): StatementCancellationResponse {
    val productDefinition = productDefinitionRepository.getSingleDashboardProductDefinition(definitionId, dashboardId)
    checkAuth(productDefinition, executionContext)
    return getRepo(productDefinition.datasource.name).cancelStatementExecution(statementId)
  }

  fun count(tableId: String): Count = Count(redshiftDataApiRepository.count(tableId))

  fun count(tableId: String, reportId: String, reportVariantId: String, filters: Map<String, String>, executionContext: ExecutionContext): Count {
    val productDefinition = productDefinitionRepository.getSingleReportProductDefinition(
      reportId,
      reportVariantId,
    )
    checkAuth(productDefinition, executionContext)
    return Count(redshiftDataApiRepository.count(tableId, validateAndMapFilters(productDefinition, filters, true)))
  }

  fun checkForScheduledDataset(
    productDefinition: SingleReportProductDefinition,
  ): String? {
    val generatedTableId = tableIdGenerator.generateScheduledDatasetId(productDefinition)
    // check if dataset configured for scheduling and table exists
    return if (productDefinition.hasDatasetScheduled() && !redshiftDataApiRepository.isTableMissing(generatedTableId.lowercase())) {
      // generate external table id
      generatedTableId
    } else {
      null
    }
  }

  fun SingleReportProductDefinition.hasDatasetScheduled(): Boolean {
    val reportScheduled = this.scheduled ?: false
    return reportScheduled && this.reportDataset.schedule != null
  }

  private fun getStatementExecutionStatus(
    multiphaseQuery: List<MultiphaseQuery>,
    datasourceName: String,
    statementId: String,
  ): StatementExecutionStatus = calculateStatementStatus(multiphaseQuery, datasourceName, statementId)

  private fun calculateStatementStatus(
    multiphaseQuery: List<MultiphaseQuery>,
    datasourceName: String,
    statementId: String,
  ): StatementExecutionStatus = multiphaseQuery.takeIf { it.size > 1 }?.let {
    redshiftDataApiRepository.getStatementStatusForMultiphaseQuery(statementId)
  } ?: getRepo(datasourceName).getStatementStatus(statementId)

  private fun getRepo(datasourceName: String): AthenaAndRedshiftCommonRepository = datasourceNameToRepo.getOrDefault(datasourceName.lowercase(), athenaApiRepository)

  private fun <K, V> toMap(entries: List<Map.Entry<K, V>>): Map<K, V> = entries.associate { it.toPair() }

  private fun formatColumnsAndApplyFormulas(
    records: List<Map<String, Any?>>,
    schemaFields: List<SchemaField>,
    formulaEngine: FormulaEngine,
  ) = records
    .map { row -> formatColumnNamesToSourceFieldNamesCasing(row, schemaFields.map(SchemaField::name)) }
    .map(formulaEngine::applyFormulas)

  fun getResultTableExpiryState(tableIds: Set<String>): List<ResultTableExpiryState> {
    val existingTableIds = redshiftDataApiRepository.findExistingTables(tableIds).toHashSet()
    if (existingTableIds.isEmpty()) {
      return tableIds.map { ResultTableExpiryState(it, true) }
    }
    return tableIds.map { tableId -> ResultTableExpiryState(tableId = tableId, expired = tableId !in existingTableIds) }
  }
}

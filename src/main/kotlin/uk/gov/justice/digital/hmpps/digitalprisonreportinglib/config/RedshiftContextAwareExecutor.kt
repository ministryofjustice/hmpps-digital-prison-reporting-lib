package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.config

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.stereotype.Component
import software.amazon.awssdk.services.redshiftdata.RedshiftDataClient
import software.amazon.awssdk.services.sts.StsClient
import software.amazon.awssdk.services.sts.auth.StsAssumeRoleCredentialsProvider
import software.amazon.awssdk.services.sts.model.AssumeRoleRequest
import software.amazon.awssdk.services.sts.model.Tag
import uk.gov.justice.digital.hmpps.digitalprisonreportinglib.context.ExecutionContext

@Component
@ConditionalOnBean(StsAssumeRoleCredentialsProvider::class)
class RedshiftContextAwareExecutor(
  private val properties: AwsProperties,
  val redshiftDataClient: RedshiftDataClient,
) {
  companion object {
    private val log = LoggerFactory.getLogger(this::class.java)
  }

  private val stsClient = StsClient.builder().region(properties.getRegion()).build()

  fun <T> executeWithContext(executionContext: ExecutionContext, clientWork: (RedshiftDataClient) -> T): T {
    val clientCreationResult = runCatching {
      val roleRequest: AssumeRoleRequest = AssumeRoleRequest.builder()
        .roleArn(properties.getStsRoleArn())
        .roleSessionName(properties.sts.roleSessionName)
        .durationSeconds(properties.sts.tokenRefreshDurationSec)
        .tags(Tag.builder().key("userUuid").value(executionContext.userInfo.uuid).build())
        .build()
      val provider = StsAssumeRoleCredentialsProvider
        .builder()
        .stsClient(stsClient)
        .refreshRequest(roleRequest)
        .asyncCredentialUpdateEnabled(true)
        .build()
      val client = RedshiftDataClient.builder()
        .region(properties.getRegion())
        .credentialsProvider(provider)
        .build()
      Pair(provider, client)
    }

    if (clientCreationResult.isFailure) {
      log.error("Error creating dynamic redshift client", clientCreationResult.exceptionOrNull())
      return clientWork(redshiftDataClient)
    }

    val (provider, client) = clientCreationResult.getOrNull()!!
    return provider.use {
      client.use { c ->
        clientWork(c)
      }
    }
  }
}

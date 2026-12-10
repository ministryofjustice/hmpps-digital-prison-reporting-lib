package uk.gov.justice.digital.hmpps.digitalprisonreportinglib.config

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
class RedshiftClientFactory(
  private val properties: AwsProperties,
) {

  fun createRedshiftClient(executionContext: ExecutionContext): RedshiftDataClient {
    val stsClient: StsClient = StsClient.builder()
      .region(properties.getRegion())
      .build()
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

    return RedshiftDataClient.builder()
      .region(properties.getRegion())
      .credentialsProvider(provider)
      .build()
  }
}

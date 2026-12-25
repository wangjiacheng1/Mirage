package com.mirage.engine.llm

import com.mirage.engine.net.TransportLog
import com.mirage.engine.net.TransportLogFormat
import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 一个供应商模型标识和展示名称，不包含价格或凭据。 */
@Serializable
data class ModelInfo(
    val id: String,
    val name: String? = null,
)

/** 获取模型目录的结果。错误分类和模型调用共用同一套，文案交给界面。 */
sealed interface ModelCatalogResult {
    data class Success(val models: List<ModelInfo>) : ModelCatalogResult
    data class Failure(val error: StreamError) : ModelCatalogResult
}

/**
 * 用普通 JSON GET 拉取模型目录。
 *
 * 不复用聊天里的逐行文本解析：模型列表不是 SSE，HTTP 客户端可以相同，
 * 请求方法和响应解析必须各走各的。凭据仅放进请求头，并沿用统一的日志脱敏。
 */
class ModelCatalogClient(
    private val client: HttpClient,
    private val log: TransportLog = TransportLog.Disabled,
    private val requestTimeout: Duration = 30.seconds,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val isLogging: Boolean = log !== TransportLog.Disabled

    suspend fun list(profile: ProviderProfile, credential: String): ModelCatalogResult {
        val headers = if (credential.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $credential")
        if (isLogging) TransportLogFormat.requestGet(profile.modelsUrl, headers).forEach(log::write)

        return try {
            withTimeout(requestTimeout) {
                val response = client.get(profile.modelsUrl) {
                    headers.forEach { (name, value) -> header(name, value) }
                    accept(ContentType.Application.Json)
                }
                if (isLogging) log.write(TransportLogFormat.responseStatus(response.status.value))

                val body = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    return@withTimeout ModelCatalogResult.Failure(
                        ProviderErrorParser.fromFailureBody(response.status.value, body),
                    )
                }
                parseModels(body)
            }
        } catch (cancelled: TimeoutCancellationException) {
            ModelCatalogResult.Failure(StreamError(StreamErrorCode.IdleTimeout))
        } catch (cancelled: CancellationException) {
            // 切服务商或离开设置页时取消任务，是正常行为，不能转成失败提示。
            throw cancelled
        } catch (_: Throwable) {
            ModelCatalogResult.Failure(StreamError(StreamErrorCode.NetworkFailure))
        }
    }

    /** 读取 OpenAI 兼容的 data 数组；忽略额外字段，拒绝空或非法目录。 */
    internal fun parseModels(body: String): ModelCatalogResult {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return malformed()
        val data = root["data"] as? JsonArray ?: return malformed()
        val models = data.mapNotNull { node ->
            val obj = node as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.trim()?.takeIf { it.isNotEmpty() }
            ModelInfo(id = id, name = name)
        }.distinctBy { it.id }
        return if (models.isEmpty()) malformed() else ModelCatalogResult.Success(models)
    }

    private fun malformed(): ModelCatalogResult =
        ModelCatalogResult.Failure(StreamError(StreamErrorCode.MalformedPayload))
}

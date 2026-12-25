package com.mirage.engine.llm

import com.mirage.engine.net.TransportLog
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** 模型目录请求、解析、失败分类与凭据脱敏。 */
class ModelCatalogClientTest {

    /** 模拟引擎在真实调度器上交付响应，不能用虚拟时间判断 HTTP 超时。 */
    private fun realTimeTest(block: suspend CoroutineScope.() -> Unit) = runTest {
        withContext(Dispatchers.Default) { block() }
    }

    private val profile = ProviderProfile(
        id = "fixture",
        name = "Fixture",
        baseUrl = "https://fixture.test/v1/",
    )
    private val sentRequests = mutableListOf<HttpRequestData>()

    private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK): HttpClient =
        HttpClient(MockEngine) {
            expectSuccess = false
            engine {
                addHandler { request ->
                    sentRequests += request
                    respond(body, status, headersOf("Content-Type", "application/json"))
                }
            }
        }

    @Test
    fun 应用GET请求模型目录并正确携带鉴权头() = realTimeTest {
        val result = ModelCatalogClient(client("""{"data":[{"id":"alpha"}]}""")).list(profile, "secret-token")

        assertIs<ModelCatalogResult.Success>(result)
        assertEquals(listOf(ModelInfo("alpha")), result.models)
        val request = sentRequests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("https://fixture.test/v1/models", request.url.toString())
        assertEquals("Bearer secret-token", request.headers["Authorization"])
    }

    @Test
    fun 保留合法模型名并去重忽略坏条目() {
        val result = ModelCatalogClient(client("")).parseModels(
            """{"data":[{"id":"alpha","name":"Alpha"},{"id":"alpha"},{"id":"beta"},{"id":""},{"id":1},{}]}"""
        )

        assertIs<ModelCatalogResult.Success>(result)
        assertEquals(listOf(ModelInfo("alpha", "Alpha"), ModelInfo("beta")), result.models)
    }

    @Test
    fun 数据为空或结构异常时明确报格式错误() {
        assertIs<ModelCatalogResult.Failure>(ModelCatalogClient(client("")).parseModels("not-json")).apply {
            assertEquals(StreamErrorCode.MalformedPayload, error.code)
        }
        assertIs<ModelCatalogResult.Failure>(ModelCatalogClient(client("")).parseModels("{}")).apply {
            assertEquals(StreamErrorCode.MalformedPayload, error.code)
        }
        assertIs<ModelCatalogResult.Failure>(ModelCatalogClient(client("")).parseModels("{\"data\":[]}")).apply {
            assertEquals(StreamErrorCode.MalformedPayload, error.code)
        }
    }

    @Test
    fun 鉴权失败沿用共享错误分类() = realTimeTest {
        val result = ModelCatalogClient(
            client("""{"error":{"code":"invalid_api_key","message":"bad"}}""",
                HttpStatusCode.Unauthorized),
        ).list(profile, "wrong-key")

        assertIs<ModelCatalogResult.Failure>(result)
        assertEquals(StreamErrorCode.Unauthorized, result.error.code)
        assertEquals("invalid_api_key", result.error.providerCode)
    }

    @Test
    fun 请求超时单独归类且不会取消外层工作() = realTimeTest {
        val client = HttpClient(MockEngine) {
            expectSuccess = false
            engine {
                addHandler {
                    delay(50)
                    respond("{}", HttpStatusCode.OK)
                }
            }
        }
        val result = ModelCatalogClient(client, requestTimeout = 1.milliseconds).list(profile, "secret")

        assertIs<ModelCatalogResult.Failure>(result)
        assertEquals(StreamErrorCode.IdleTimeout, result.error.code)
    }

    @Test
    fun 请求日志强制抹去凭据() = realTimeTest {
        val logs = mutableListOf<String>()
        val modelClient = ModelCatalogClient(
            client("""{"data":[{"id":"alpha"}]}"""),
            log = TransportLog { logs += it },
        )

        modelClient.list(profile, "secret-value")

        assertTrue(logs.any { it.contains("****(12 chars)") })
        assertFalse(logs.any { it.contains("secret-value") })
    }
}

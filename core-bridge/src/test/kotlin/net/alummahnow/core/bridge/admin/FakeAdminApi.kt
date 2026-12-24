package net.alummahnow.core.bridge.admin

import java.util.Collections
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals

/**
 * The admin-api routes this app may call: a copy of `apps/admin-api/contracts/native-admin-routes.json` in AlUmmahNow, where a test
 * checks that the server has each one. [FakeAdminApis] refuses any other, so a new call needs its route there first.
 */
internal object AdminRoutes {
    private val known: List<List<String>> by lazy {
        val file = checkNotNull(javaClass.getResource("/fixtures/native-admin-routes.json")).readText()
        FakeAdminApi.json(file).jsonObject.getValue("android").jsonArray.map { steps(it.jsonPrimitive.content) }
    }

    private fun steps(route: String) = route.replaceFirst(' ', '/').split('/')

    fun has(line: String): Boolean {
        val asked = steps(line.substringBefore('?'))
        return known.any { route ->
            route.size == asked.size && route.zip(asked).all { (step, it) -> if (step.startsWith(":")) it.isNotEmpty() else step == it }
        }
    }
}

/** admin-api with made-up answers by path, with or without its query; anything else is a 404. It keeps what it was asked. */
internal class FakeAdminApi(private val answers: Map<String, String>, private val refusals: Map<String, Pair<Int, String>> = emptyMap()) {
    class Asked(val line: String, val body: JsonElement?, val key: String?)

    val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf())
    val lines: List<String> get() = asked.map { it.line }

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val whole = checkNotNull(request.path)
                val path = whole.substringBefore('?')
                val body = request.body.readUtf8()
                asked +=
                    Asked("${request.method} $whole", body.takeIf(String::isNotEmpty)?.let(::json), request.getHeader("Idempotency-Key"))
                val refusal = refusals[whole] ?: refusals[path]
                val answer = answers[whole] ?: answers[path]
                return when {
                    refusal != null -> MockResponse().setResponseCode(refusal.first).setBody(refusal.second)
                    answer != null -> MockResponse().setBody("""{"success":true,"result":$answer}""")
                    else -> MockResponse().setResponseCode(NOT_FOUND).setBody("{}")
                }
            }
        }
        start()
    }
    val base: String = server.url("/").toString()
    val http = AdminHttp(base, { "tok" })

    fun close() = server.shutdown()

    companion object {
        private const val NOT_FOUND = 404

        fun json(text: String): JsonElement = Json.parseToJsonElement(text)

        fun refusal(code: String) = """{"success":false,"error":"$code","code":"$code"}"""
    }
}

/** Closes every server a test opened. */
internal class FakeAdminApis : org.junit.rules.ExternalResource() {
    private val open = mutableListOf<FakeAdminApi>()

    operator fun invoke(vararg answers: Pair<String, String>, refusals: Map<String, Pair<Int, String>> = emptyMap()) =
        FakeAdminApi(mapOf(*answers), refusals).also { open += it }

    override fun after() {
        open.forEach(FakeAdminApi::close)
        val unknown = open.flatMap { it.lines }.filterNot(AdminRoutes::has)
        assertEquals("only routes the server has", emptyList<String>(), unknown)
    }
}

internal suspend inline fun <reified E : Throwable> refusedWith(crossinline work: suspend () -> Any?): E {
    val error = runCatching { work() }.exceptionOrNull()
    return error as? E ?: throw AssertionError("expected ${E::class.simpleName}, was $error")
}

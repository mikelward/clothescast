package app.clothescast.core.data.tts

import app.clothescast.core.data.insight.GeminiCallPlan
import app.clothescast.core.data.insight.GeminiCallPlanner
import app.clothescast.core.data.insight.GeminiEndpoint
import app.clothescast.core.domain.model.HolidayId
import app.clothescast.core.domain.model.TtsStyle
import app.clothescast.core.domain.model.holidayTtsStyle
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.util.Base64
import java.util.Locale

class GeminiTtsClientTest {

    private fun mockClient(
        responseBody: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        captureRequest: (HttpRequestData) -> Unit = {},
    ): HttpClient {
        val engine = MockEngine { request ->
            captureRequest(request)
            respond(
                content = ByteReadChannel(responseBody),
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return HttpClient(engine) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }
    }

    /**
     * Mimics `:app`'s BYOK branch — direct to Google, key in
     * `x-goog-api-key`. Mirrors the production planner so the test
     * exercises the same wiring without depending on Android types.
     */
    private fun directPlanner(key: String): GeminiCallPlanner = GeminiCallPlanner {
        GeminiCallPlan(
            endpoint = GeminiEndpoint.Direct,
            applyAuth = { it.headers.append("x-goog-api-key", key) },
        )
    }

    @Test
    fun `a preview on the shared proxy is labeled, a cast is not`() = runTest {
        val headers = mutableListOf<String?>()
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { headers += it.headers[TTS_PURPOSE_HEADER] },
            callPlanner = {
                GeminiCallPlan(
                    endpoint = GeminiEndpoint(host = "example-proxy.test", apiVersion = "v1"),
                    applyAuth = {},
                )
            },
        )

        client.synthesize(text = "hello", preview = true)
        client.synthesize(text = "hello")

        headers shouldBe listOf("preview", null)
    }

    @Test
    fun `a BYOK preview goes to Google without the purpose header`() = runTest {
        var header: String? = "unset"
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { header = it.headers[TTS_PURPOSE_HEADER] },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", preview = true)

        header shouldBe null
    }

    @Test
    fun `posts to the default tts model endpoint with the api key header`() = runTest {
        var captured: HttpRequestData? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { captured = it },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello")

        val req = checkNotNull(captured)
        req.url.host shouldBe GEMINI_HOST
        req.url.encodedPath shouldBe "/v1beta/models/gemini-3.8-flash-lite-tts:generateContent"
        req.headers["x-goog-api-key"] shouldBe "test-key"
    }

    @Test
    fun `languages Flash-Lite doesn't cover go to the full Flash model`() = runTest {
        val paths = mutableListOf<String>()
        val proxyModels = mutableListOf<String?>()
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                paths += it.url.encodedPath
                proxyModels += it.headers[GEMINI_MODEL_HEADER]
            },
            callPlanner = {
                GeminiCallPlan(
                    endpoint = GeminiEndpoint(host = "example-proxy.test", apiVersion = "v1"),
                    applyAuth = {},
                )
            },
        )

        client.synthesize(text = "hej", locale = Locale.forLanguageTag("sv-SE"))
        client.synthesize(text = "sawasdee", locale = Locale.forLanguageTag("th-TH"))
        client.synthesize(text = "hello", locale = Locale.UK)
        client.synthesize(text = "hello")

        paths shouldBe listOf(
            "/v1/models/gemini-3.8-flash-tts:generateContent",
            "/v1/models/gemini-3.8-flash-tts:generateContent",
            "/v1/models/gemini-3.8-flash-lite-tts:generateContent",
            "/v1/models/gemini-3.8-flash-lite-tts:generateContent",
        )
        // The proxy routes by the header, so it must name the same model.
        proxyModels shouldBe listOf(
            "gemini-3.8-flash-tts",
            "gemini-3.8-flash-tts",
            "gemini-3.8-flash-lite-tts",
            "gemini-3.8-flash-lite-tts",
        )
    }

    @Test
    fun `a BYOK call names its model only in the path`() = runTest {
        var captured: HttpRequestData? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { captured = it },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "moi", locale = Locale.forLanguageTag("fi-FI"))

        val req = checkNotNull(captured)
        req.url.encodedPath shouldBe "/v1beta/models/gemini-3.8-flash-tts:generateContent"
        req.headers[GEMINI_MODEL_HEADER] shouldBe null
    }

    @Test
    fun `every language Flash-Lite lacks takes the full model, and nothing else does`() {
        for (tag in listOf("fi-FI", "lt-LT", "sl-SI", "sv-SE", "sw-KE", "th-TH")) {
            withClue(tag) { geminiTtsModelFor(Locale.forLanguageTag(tag)) shouldBe GEMINI_TTS_FULL_MODEL }
        }
        for (tag in listOf("en-US", "en-GB", "de-DE", "nb-NO", "da-DK", "et-EE", "he-IL", "ja-JP")) {
            withClue(tag) { geminiTtsModelFor(Locale.forLanguageTag(tag)) shouldBe DEFAULT_GEMINI_TTS_MODEL }
        }
        geminiTtsModelFor(null) shouldBe DEFAULT_GEMINI_TTS_MODEL
    }

    @Test
    fun `request allows a slow synthesis longer than the default read timeout`() = runTest {
        var captured: HttpRequestData? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { captured = it },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", style = TtsStyle.VAMPIRE)

        val timeout = checkNotNull(captured).getCapabilityOrNull(HttpTimeoutCapability)
        checkNotNull(timeout).socketTimeoutMillis shouldBe GEMINI_TTS_SOCKET_TIMEOUT_MS
        (GEMINI_TTS_SOCKET_TIMEOUT_MS > 10_000L) shouldBe true
    }

    @Test
    fun `the vampire always speaks in Algenib`() = runTest {
        var body: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                body = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", voiceName = "Charon", style = TtsStyle.VAMPIRE)
        checkNotNull(body).shouldContain("\"voiceName\":\"Algenib\"")

        client.synthesize(text = "hello", voiceName = "Charon", style = TtsStyle.PIRATE)
        checkNotNull(body).shouldContain("\"voiceName\":\"Charon\"")
    }

    @Test
    fun `the president always speaks in Charon`() = runTest {
        var body: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                body = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", voiceName = "Algenib", style = TtsStyle.PRESIDENT)
        checkNotNull(body).shouldContain("\"voiceName\":\"Charon\"")
    }

    @Test
    fun `Father Christmas always speaks in Algenib`() = runTest {
        var body: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                body = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", voiceName = "Charon", style = TtsStyle.FATHER_CHRISTMAS)
        checkNotNull(body).shouldContain("\"voiceName\":\"Algenib\"")
    }

    @Test
    fun `request body includes responseModalities AUDIO`() = runTest {
        // Regression for the kotlinx.serialization `encodeDefaults = false` trap:
        // when the runtime value equals the declared default, the field is dropped
        // and Gemini falls back to its TEXT modality default — which a TTS model
        // can't satisfy ("The requested combination of response modalities (TEXT)
        // is not supported by the model.").
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello")

        val body = checkNotNull(capturedBody)
        body.shouldContain("\"responseModalities\":[\"AUDIO\"]")
    }

    @Test
    fun `the spoken text is only the words and the direction rides in speech metadata`() = runTest {
        // Gemini 3.8 TTS reads the text part verbatim, so a directive joined
        // onto it would be read out ("Read the following weather forecast…").
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello world", locale = Locale.UK)

        val part = onlyPart(checkNotNull(capturedBody))
        part["text"]!!.jsonPrimitive.content shouldBe "hello world"
        val style = part["speechMetadata"]!!.jsonObject["style"]!!.jsonPrimitive.content
        style.shouldContain("weather presenter on the national news")
        style.shouldNotContain("hello world")
    }

    @Test
    fun `a persona's direction rides in speech metadata too`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "ahoy", locale = Locale.UK, style = TtsStyle.PIRATE)

        val part = onlyPart(checkNotNull(capturedBody))
        part["text"]!!.jsonPrimitive.content shouldBe "ahoy"
        val style = part["speechMetadata"]!!.jsonObject["style"]!!.jsonPrimitive.content
        style.shouldContain("swaggering pirate")
        style.shouldContain("Speak in British English.")
    }

    @Test
    fun `an English forecast names its English in languageCode, not in accent words`() = runTest {
        // On Gemini 3.8 every en-AU accent phrase tried pulled somewhere else
        // ("General" toward American, "educated" toward British); the
        // language code held the accent with none (docs/voice-evals.md).
        for (tag in listOf("en-AU", "en-CA", "en-ZA", "en-IN")) {
            var capturedBody: String? = null
            val client = GeminiTtsClient(
                httpClient = mockClient(SUCCESS_BODY) {
                    capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                        .bytes()
                        .toString(Charsets.UTF_8)
                },
                callPlanner = directPlanner("test-key"),
            )

            client.synthesize(text = "hello", locale = Locale.forLanguageTag(tag))

            val body = checkNotNull(capturedBody)
            withClue(tag) {
                styleOf(body) shouldBe "${GEMINI_TTS_STYLE_FORECASTER_EN}\n\n$GEMINI_TTS_STATEMENT_INTONATION"
                speechConfigOf(body)["languageCode"]!!.jsonPrimitive.content shouldBe tag
                body.shouldNotContain("accent")
            }
        }
    }

    @Test
    fun `a British forecast asks for a British accent as well as sending the code`() = runTest {
        // The code alone let "Today, it will be cold." come out American.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", locale = Locale.UK)

        val body = checkNotNull(capturedBody)
        styleOf(body) shouldBe "${GEMINI_TTS_STYLE_FORECASTER_EN}\n\n" +
            "Speak with a Standard British accent.\n\n$GEMINI_TTS_STATEMENT_INTONATION"
        speechConfigOf(body)["languageCode"]!!.jsonPrimitive.content shouldBe "en-GB"
    }

    @Test
    fun `every style and language asks for a falling end on short statements`() = runTest {
        // A bare "Rain." read with a question's rise sounds unsure; the
        // instruction has to reach every request, personas and non-English
        // forecasters included, not only the English forecaster.
        val locales = listOf(null, Locale.US, Locale.UK, Locale.GERMANY, Locale.forLanguageTag("ja"))
        for (style in TtsStyle.entries) {
            for (locale in locales) {
                var capturedBody: String? = null
                val client = GeminiTtsClient(
                    httpClient = mockClient(SUCCESS_BODY) {
                        capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                            .bytes()
                            .toString(Charsets.UTF_8)
                    },
                    callPlanner = directPlanner("test-key"),
                )

                client.synthesize(text = "Rain.", locale = locale, style = style)

                withClue("style=$style locale=$locale") {
                    val body = checkNotNull(capturedBody)
                    styleOf(body).shouldContain("end each one with a falling tone")
                    onlyPart(body)["text"]!!.jsonPrimitive.content shouldBe "Rain."
                }
            }
        }
    }

    @Test
    fun `American English gets the warmer evening-news anchor`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", locale = Locale.US)

        val body = checkNotNull(capturedBody)
        styleOf(body) shouldBe "${GEMINI_TTS_STYLE_FORECASTER_EN_US}\n\n$GEMINI_TTS_STATEMENT_INTONATION"
        speechConfigOf(body)["languageCode"]!!.jsonPrimitive.content shouldBe "en-US"
    }

    @Test
    fun `the language code keeps only the language and region`() {
        // Android 14's regional preferences add extensions like -u-mu-celsius
        // to the device locale; they say nothing about speech.
        speechLanguageCodeFor(TtsStyle.WEATHER_FORECASTER, Locale.forLanguageTag("en-AU-u-mu-celsius")) shouldBe "en-AU"
        speechLanguageCodeFor(TtsStyle.WEATHER_FORECASTER, Locale.ENGLISH) shouldBe "en"
    }

    @Test
    fun `personas and other languages send no language code`() = runTest {
        // Only the English forecaster was listened to with one; a persona's
        // own accent (an Irish leprechaun, a Transylvanian count) could fight it.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "ahoy", locale = Locale.UK, style = TtsStyle.PIRATE)
        speechConfigOf(checkNotNull(capturedBody)).containsKey("languageCode") shouldBe false
        styleOf(checkNotNull(capturedBody)).shouldContain("Speak in British English.")

        client.synthesize(text = "hallo", locale = Locale.GERMANY)
        speechConfigOf(checkNotNull(capturedBody)).containsKey("languageCode") shouldBe false
        styleOf(checkNotNull(capturedBody)).shouldContain("national news service")

        client.synthesize(text = "hello")
        speechConfigOf(checkNotNull(capturedBody)).containsKey("languageCode") shouldBe false
    }

    @Test
    fun `request body includes a german directive for de locale`() = runTest {
        // German is the first non-English entry in the directive table — verifies
        // the language-only fallback (no language-COUNTRY entry) actually fires
        // and that the model is told to read the prose as German rather than
        // the en-default North American English.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hallo", locale = Locale.forLanguageTag("de-DE"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("Sprich auf Deutsch")
        // de-DE gets the Hochdeutsch fallback, not an Austrian or Swiss directive
        body.shouldNotContain("österreichischen")
        body.shouldNotContain("deutschschweizerischen")
    }

    @Test
    fun `request body includes a french directive for non-enumerated fr variants`() = runTest {
        // Bare `fr` is a declared app locale and fr-CH / fr-BE resolve through
        // the language-only fallback — without a bare `fr` key those devices
        // got no French steering at all while France and Québec did.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "bonjour", locale = Locale.forLanguageTag("fr-CH"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("Parle en français.")
        // The regional entries stay reserved for their own tags.
        body.shouldNotContain("parisien")
        body.shouldNotContain("québécois")
    }

    @Test
    fun `request body includes a spanish directive for non-enumerated es variants`() = runTest {
        // Same fallback shape as `fr`: bare `es` is a declared app locale and
        // es-AR / es-US resolve through the language-only key.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hola", locale = Locale.forLanguageTag("es-AR"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("Habla en español.")
        body.shouldNotContain("castellano")
        body.shouldNotContain("mexicano")
    }

    @Test
    fun `request body includes an austrian accent directive for de-AT locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hallo", locale = Locale.forLanguageTag("de-AT"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("österreichischen")
        body.shouldNotContain("hochdeutschen")
    }

    @Test
    fun `request body includes a swiss german accent directive for de-CH locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hallo", locale = Locale.forLanguageTag("de-CH"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("deutschschweizerischen")
        body.shouldNotContain("hochdeutschen")
    }

    @Test
    fun `request body includes a european portuguese directive for pt-PT locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "olá", locale = Locale.forLanguageTag("pt-PT"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("português europeu")
        // Must not pick up the Brazilian directive
        body.shouldNotContain("brasileiro")
    }

    @Test
    fun `request body includes a taiwanese mandarin directive for zh-TW locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "你好", locale = Locale.forLanguageTag("zh-TW"))

        val body = checkNotNull(capturedBody)
        // zh-TW uses the Traditional Chinese "國語" (guóyǔ) directive,
        // not the Simplified Chinese "普通话" (pǔtōnghuà) fallback.
        body.shouldContain("國語")
        body.shouldNotContain("普通话")
    }

    @Test
    fun `request body picks the saudi arabic directive for ar-SA locale`() = runTest {
        // PR #218 split the previously-language-only `ar` directive into four
        // country-specific entries so the picker variants we offer in
        // Settings actually steer Gemini, not just label the picker. Pin on
        // the country-distinct "بنطق سعودي" (Saudi pronunciation) so a swap
        // to a different country's directive surfaces here.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hi", locale = Locale.forLanguageTag("ar-SA"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("بنطق سعودي")
    }

    @Test
    fun `request body picks the egyptian arabic directive for ar-EG locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hi", locale = Locale.forLanguageTag("ar-EG"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("بنطق مصري")
    }

    @Test
    fun `request body picks the emirati arabic directive for ar-AE locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hi", locale = Locale.forLanguageTag("ar-AE"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("بنطق إماراتي")
    }

    @Test
    fun `request body picks the moroccan arabic directive for ar-MA locale`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hi", locale = Locale.forLanguageTag("ar-MA"))

        val body = checkNotNull(capturedBody)
        body.shouldContain("بنطق مغربي")
    }

    @Test
    fun `request body falls back to the bare ar directive for unrecognised arabic variants`() = runTest {
        // ar-LB (Lebanon) isn't enumerated — fall through to the language-only
        // `ar` entry so the model still gets a "read this in Arabic" nudge
        // rather than no directive at all. Pinning on the bare `ar` directive
        // (no country word) verifies the language-only fallback path.
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hi", locale = Locale.forLanguageTag("ar-LB"))

        val body = checkNotNull(capturedBody)
        // Bare `ar` directive omits both the country adjective and the
        // "الفصحى" (MSA) marker — the trailing period right after "بالعربية"
        // is unique to this fallback (country variants continue with
        // " الفصحى بنطق <country>." and have a space, not a period, there).
        body.shouldContain("اقرأ النص التالي بالعربية.")
        body.shouldNotContain("سعودي")
        body.shouldNotContain("مصري")
    }

    @Test
    fun `character styles get a bare language hint not the full accent directive`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello", locale = Locale.UK, style = TtsStyle.PIRATE)

        val body = checkNotNull(capturedBody)
        body.shouldContain("Speak in British English.")
        // Full accent directive must not appear — it conflicts with the persona.
        body.shouldNotContain("Standard British accent")
    }

    @Test
    fun `weather forecaster still gets the full accent directive not the bare language hint`() = runTest {
        var capturedBody: String? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) {
                capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                    .bytes()
                    .toString(Charsets.UTF_8)
            },
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hallo", locale = Locale.forLanguageTag("de-AT"), style = TtsStyle.WEATHER_FORECASTER)

        val body = checkNotNull(capturedBody)
        body.shouldContain("österreichischen Akzent")
        body.shouldNotContain("Speak in Austrian German.")
    }

    @Test
    fun `unwraps a wav response to its samples at the file's sample rate`() = runTest {
        // Gemini 3.8 TTS returns a whole WAV file. Played as raw PCM, its
        // 44-byte header would click, and the rate would be a guess.
        val client = GeminiTtsClient(
            httpClient = mockClient(
                audioBody("audio/wav", WavEncoder.encode(PcmAudio(bytes = SPEECH, sampleRate = 16_000))),
            ),
            callPlanner = directPlanner("test-key"),
        )

        val audio = client.synthesize(text = "hello")

        audio.bytes.toList() shouldBe SPEECH.toList()
        audio.sampleRate shouldBe 16_000
    }

    @Test
    fun `joins a clip split across several audio parts`() = runTest {
        val first = byteArrayOf(1, 2, 3, 4)
        val second = byteArrayOf(5, 6)
        val parts = listOf(first, second).joinToString(",") { samples ->
            val wav = Base64.getEncoder().encodeToString(WavEncoder.encode(PcmAudio(samples, 24_000)))
            """{"inlineData":{"mimeType":"audio/wav","data":"$wav"}}"""
        }
        val client = GeminiTtsClient(
            httpClient = mockClient("""{"candidates":[{"content":{"parts":[$parts]}}]}"""),
            callPlanner = directPlanner("test-key"),
        )

        client.synthesize(text = "hello").bytes.toList() shouldBe (first + second).toList()
    }

    @Test
    fun `decodes headerless pcm and parses sample rate from mime type`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(audioBody("audio/L16;codec=pcm;rate=22050", SPEECH)),
            callPlanner = directPlanner("test-key"),
        )

        val audio = client.synthesize(text = "hello")

        audio.bytes.toList() shouldBe SPEECH.toList()
        audio.sampleRate shouldBe 22_050
    }

    @Test
    fun `refuses audio labelled wav that has no wav header`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(audioBody("audio/wav", SPEECH)),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<UnsupportedTtsAudioException> { client.synthesize(text = "hello") }

        isRetryableGeminiTtsFailure(ex) shouldBe false
    }

    @Test
    fun `the vampire's audio opens with the organ and other styles' doesn't`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY),
            callPlanner = directPlanner("test-key"),
        )
        val speech = SPEECH.toList()
        val organ = OrganSting.pcm(24_000)

        val vampire = client.synthesize(text = "hello", style = TtsStyle.VAMPIRE)

        vampire.sampleRate shouldBe 24_000
        vampire.bytes.copyOfRange(0, organ.size).contentEquals(organ) shouldBe true
        vampire.bytes.copyOfRange(organ.size, vampire.bytes.size).toList() shouldBe speech
        client.synthesize(text = "hello", style = TtsStyle.PIRATE).bytes.toList() shouldBe speech
    }

    @Test
    fun `Father Christmas's audio opens with sleigh bells`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY),
            callPlanner = directPlanner("test-key"),
        )
        val speech = SPEECH.toList()
        val bells = SleighBells.pcm(24_000)

        val santa = client.synthesize(text = "hello", style = TtsStyle.FATHER_CHRISTMAS)

        santa.bytes.copyOfRange(0, bells.size).contentEquals(bells) shouldBe true
        santa.bytes.copyOfRange(bells.size, santa.bytes.size).toList() shouldBe speech
    }

    @Test
    fun `uses the planner's endpoint and lets it attach auth headers`() = runTest {
        // Mirrors `:app`'s shared-key path: a different host and a pair of
        // proxy-only headers (App Check token + Firebase install ID),
        // *no* `x-goog-api-key`. Locks in that GeminiTtsClient no longer
        // assumes a single backend or auth shape.
        var captured: HttpRequestData? = null
        val client = GeminiTtsClient(
            httpClient = mockClient(SUCCESS_BODY) { captured = it },
            callPlanner = GeminiCallPlanner {
                GeminiCallPlan(
                    endpoint = GeminiEndpoint(host = "example-proxy.test", apiVersion = "v1"),
                    applyAuth = {
                        it.headers.append("X-Firebase-AppCheck", "fake-app-check-token")
                        it.headers.append("X-Install-Id", "fake-fid")
                    },
                )
            },
        )

        client.synthesize(text = "hello")

        val req = checkNotNull(captured)
        req.url.host shouldBe "example-proxy.test"
        req.url.encodedPath shouldBe "/v1/models/gemini-3.8-flash-lite-tts:generateContent"
        req.headers["X-Firebase-AppCheck"] shouldBe "fake-app-check-token"
        req.headers["X-Install-Id"] shouldBe "fake-fid"
        req.headers["x-goog-api-key"] shouldBe null
    }

    @Test
    fun `throws GeminiTtsHttpException with parsed error message on 400`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(
                status = HttpStatusCode.BadRequest,
                responseBody = """
                    {"error":{"code":400,"message":"Invalid voice 'Nope'.","status":"INVALID_ARGUMENT"}}
                """.trimIndent(),
            ),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<GeminiTtsHttpException> { client.synthesize(text = "hi") }

        ex.status shouldBe HttpStatusCode.BadRequest
        ex.message shouldBe "Gemini TTS HTTP 400: Invalid voice 'Nope'."
        // Should NOT contain the raw JSON envelope keys — that's what made the old
        // toast unreadable.
        ex.message!!.shouldNotContain("INVALID_ARGUMENT")
        ex.message!!.shouldNotContain("\"error\"")
    }

    @Test
    fun `surfaces a placeholder when the error body is empty`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(
                status = HttpStatusCode.BadGateway,
                responseBody = "",
            ),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<GeminiTtsHttpException> { client.synthesize(text = "hi") }

        ex.message shouldBe "Gemini TTS HTTP 502: (empty body)"
    }

    @Test
    fun `falls back to truncated raw body when error envelope is unparseable`() = runTest {
        val raw = "x".repeat(500)
        val client = GeminiTtsClient(
            httpClient = mockClient(
                status = HttpStatusCode.InternalServerError,
                responseBody = raw,
            ),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<GeminiTtsHttpException> { client.synthesize(text = "hi") }

        ex.message!!.shouldContain("Gemini TTS HTTP 500: ")
        // Truncated to the 160-char excerpt cap, not the full 500-char body.
        (ex.message!!.length < 250) shouldBe true
    }

    @Test
    fun `throws GeminiTtsDailyQuotaExhaustedException on shared-key proxy 429`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient(
                status = HttpStatusCode.TooManyRequests,
                responseBody = """
                    {"error":"daily_quota_exhausted","limit":5,"resetAtUtc":"2026-06-01T00:00:00.000Z"}
                """.trimIndent(),
            ),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<GeminiTtsDailyQuotaExhaustedException> { client.synthesize(text = "hi") }

        ex.limit shouldBe 5
        ex.resetAtUtc shouldBe "2026-06-01T00:00:00.000Z"
        // Friendly copy — the Voice settings preview Toast shows this
        // directly, so it must read as user-facing English, not as a
        // raw error token.
        ex.message!!.shouldContain("Free TTS limit reached for today")
        ex.message!!.shouldNotContain("daily_quota_exhausted")
    }

    @Test
    fun `falls back to GeminiTtsHttpException on a non-quota 429 body`() = runTest {
        // Generic Gemini rate-limit response (BYOK path or proxy forwarding
        // a Gemini-side 429) keeps the existing path, not the typed quota
        // exception — surfacing the upstream message in the Toast is more
        // useful than the friendly "free limit" copy when the user's own
        // key is the one being throttled.
        val client = GeminiTtsClient(
            httpClient = mockClient(
                status = HttpStatusCode.TooManyRequests,
                responseBody = """
                    {"error":{"code":429,"message":"Rate limit exceeded.","status":"RESOURCE_EXHAUSTED"}}
                """.trimIndent(),
            ),
            callPlanner = directPlanner("test-key"),
        )

        val ex = shouldThrow<GeminiTtsHttpException> { client.synthesize(text = "hi") }

        ex.status shouldBe HttpStatusCode.TooManyRequests
        ex.message shouldBe "Gemini TTS HTTP 429: Rate limit exceeded."
    }

    @Test
    fun `request body uses each character-register directive for the matching TtsStyle`() = runTest {
        // One assertion per playful / persona register: pick a phrase that
        // only that directive contains and verify it lands in the prompt
        // when the style is set. Drives the `when` arm wiring in
        // styleDirectiveFor() — adding a new TtsStyle without adding the
        // map entry here is the regression this catches.
        val signatures: Map<TtsStyle, String> = mapOf(
            TtsStyle.PIRATE to "swaggering pirate",
            TtsStyle.COWBOY to "Old West drawl",
            TtsStyle.SCIFI_NARRATOR to "British science-fiction narrator",
            TtsStyle.SCIENCE_TEACHER to "high school science teacher",
            TtsStyle.HISTORIAN to "history documentary",
            TtsStyle.SPORTSCASTER to "animated sportscaster",
            TtsStyle.STADIUM_ANNOUNCER to "stadium announcer",
            TtsStyle.STORYTELLER to "storyteller",
            TtsStyle.FITNESS_INSTRUCTOR to "fitness instructor",
            TtsStyle.MORNING_PRESENTER to "morning radio presenter",
            TtsStyle.FATHER_CHRISTMAS to "Father Christmas",
            TtsStyle.VAMPIRE to "vampire count",
            TtsStyle.NEW_YEARS_HOST to "New Year's Eve party host",
            TtsStyle.LEPRECHAUN to "mischievous leprechaun",
            TtsStyle.KING to "King Charles III",
            TtsStyle.QUEEN to "Queen Elizabeth II",
            TtsStyle.PRESIDENT to "revered American president",
        )

        for ((style, signature) in signatures) {
            var capturedBody: String? = null
            val client = GeminiTtsClient(
                httpClient = mockClient(SUCCESS_BODY) {
                    capturedBody = (it.body as io.ktor.http.content.OutgoingContent.ByteArrayContent)
                        .bytes()
                        .toString(Charsets.UTF_8)
                },
                callPlanner = directPlanner("test-key"),
            )

            client.synthesize(text = "hello world", style = style)

            val body = checkNotNull(capturedBody) { "no body captured for style=$style" }
            withClue("style=$style") {
                body.shouldContain(signature)
                body.shouldContain("hello world")
                // Baseline NORMAL phrasing must not leak into a non-NORMAL style.
                body.shouldNotContain("national news service")
            }
        }
    }

    @Test
    fun `styleDirectiveFor maps every TtsStyle to its directive constant`() {
        // Direct unit test of the pure `when` mapping. The integration-style
        // test above (`request body uses each character-register directive
        // for the matching TtsStyle`) exercises this through the full HTTP
        // path; this one pins each arm without spinning up an HttpClient so
        // a broken mapping fails fast and points at the right function.
        //
        // The map's keys double as an exhaustiveness check: when a new
        // TtsStyle is added, the `when` compile error in styleDirectiveFor
        // fires first, but if someone defaults the new arm to a
        // placeholder the `expected.keys shouldBe TtsStyle.entries.toSet()`
        // assertion below surfaces the gap.
        val expected: Map<TtsStyle, String> = mapOf(
            TtsStyle.WEATHER_FORECASTER to GEMINI_TTS_STYLE_DIRECTIVE_WEATHER_FORECASTER,
            TtsStyle.SCIENCE_TEACHER to GEMINI_TTS_STYLE_DIRECTIVE_SCIENCE_TEACHER,
            TtsStyle.HISTORIAN to GEMINI_TTS_STYLE_DIRECTIVE_HISTORIAN,
            TtsStyle.SPORTSCASTER to GEMINI_TTS_STYLE_DIRECTIVE_SPORTSCASTER,
            TtsStyle.STADIUM_ANNOUNCER to GEMINI_TTS_STYLE_DIRECTIVE_STADIUM_ANNOUNCER,
            TtsStyle.STORYTELLER to GEMINI_TTS_STYLE_DIRECTIVE_STORYTELLER,
            TtsStyle.FITNESS_INSTRUCTOR to GEMINI_TTS_STYLE_DIRECTIVE_FITNESS_INSTRUCTOR,
            TtsStyle.MORNING_PRESENTER to GEMINI_TTS_STYLE_DIRECTIVE_MORNING_PRESENTER,
            TtsStyle.PIRATE to GEMINI_TTS_STYLE_DIRECTIVE_PIRATE,
            TtsStyle.COWBOY to GEMINI_TTS_STYLE_DIRECTIVE_COWBOY,
            TtsStyle.SCIFI_NARRATOR to GEMINI_TTS_STYLE_DIRECTIVE_SCIFI_NARRATOR,
            TtsStyle.FATHER_CHRISTMAS to GEMINI_TTS_STYLE_DIRECTIVE_FATHER_CHRISTMAS,
            TtsStyle.VAMPIRE to GEMINI_TTS_STYLE_DIRECTIVE_VAMPIRE,
            TtsStyle.NEW_YEARS_HOST to GEMINI_TTS_STYLE_DIRECTIVE_NEW_YEARS_HOST,
            TtsStyle.LEPRECHAUN to GEMINI_TTS_STYLE_DIRECTIVE_LEPRECHAUN,
            TtsStyle.KING to GEMINI_TTS_STYLE_DIRECTIVE_KING,
            TtsStyle.QUEEN to GEMINI_TTS_STYLE_DIRECTIVE_QUEEN,
            TtsStyle.PRESIDENT to GEMINI_TTS_STYLE_DIRECTIVE_PRESIDENT,
        )

        expected.keys shouldBe TtsStyle.entries.toSet()

        for ((style, directive) in expected) {
            withClue("style=$style") {
                styleDirectiveFor(style) shouldBe directive
            }
        }
    }

    @Test
    fun `the vampire always ends with a sinister laugh`() {
        // "May add" left the laugh to chance; Flash skipped it more often than Pro.
        val directive = styleDirectiveFor(TtsStyle.VAMPIRE)

        directive.shouldContain("end with a slow, sinister laugh")
        directive.shouldNotContain("or a slow, sinister laugh")
    }

    @Test
    fun `holiday personas ask for the character, not an ordinary speaker`() {
        // Asked politely, Gemini read these as everyday voices. The King, the
        // sci-fi narrator and the president scored better as they were.
        val holidayPersonas = HolidayId.entries.mapNotNull(::holidayTtsStyle).toSet() -
            setOf(TtsStyle.KING, TtsStyle.SCIFI_NARRATOR, TtsStyle.PRESIDENT)

        for (style in holidayPersonas) {
            withClue("style=$style") {
                val directive = styleDirectiveFor(style)
                listOf("over-the-top", "unmistakabl").any { it in directive } shouldBe true
            }
        }
    }

    @Test
    fun `holiday personas end on the forecast`() {
        // A trailing laugh or catchphrase makes the forecast harder to remember.
        for (style in listOf(TtsStyle.FATHER_CHRISTMAS, TtsStyle.NEW_YEARS_HOST, TtsStyle.PIRATE)) {
            withClue("style=$style") {
                styleDirectiveFor(style).shouldContain("end on the forecast itself, with nothing added after it")
            }
        }
    }

    @Test
    fun `the leprechaun is a cartoon character, not an ordinary Irish speaker`() {
        // "A lilting Irish brogue" alone read as a normal Irish voice.
        val directive = styleDirectiveFor(TtsStyle.LEPRECHAUN)

        directive.shouldContain("not an ordinary Irish person")
        directive.shouldContain("squeaky little voice")
        directive.shouldContain("end on the forecast itself, with nothing added after it")
    }

    @Test
    fun `styleDirectiveFor returns the B2 weather-forecaster variant for WEATHER_FORECASTER`() {
        // styleDirectiveFor is locale-agnostic: the B2 wording every
        // non-English forecast takes. English routing lives in
        // englishForecasterStyleFor.
        val directive = styleDirectiveFor(TtsStyle.WEATHER_FORECASTER)

        directive shouldBe GEMINI_TTS_STYLE_DIRECTIVE_WEATHER_FORECASTER
        directive.shouldNotContain("standard variety, not a regional dialect")
    }

    @Test
    fun `throws GeminiTtsEmptyResponseException when response has no inline audio`() = runTest {
        val client = GeminiTtsClient(
            httpClient = mockClient("""{"candidates":[]}"""),
            callPlanner = directPlanner("test-key"),
        )

        shouldThrow<GeminiTtsEmptyResponseException> { client.synthesize(text = "hi") }
    }

    @Test
    fun `legacy ISO-639 language codes map to the directive tables' modern keys`() {
        // Android's Locale.getLanguage() reports "iw" / "in" / "ji" for
        // Hebrew / Indonesian / Yiddish — even for a locale built from the
        // modern tag "he-IL" — while JVMs since JDK 17 report the modern
        // codes, so this can only be covered at the string seam. Without the
        // normalization, the on-device lookup misses the "he" / "id" entries
        // and Hebrew / Indonesian voices lose their language steering.
        modernLanguageCode("iw") shouldBe "he"
        modernLanguageCode("in") shouldBe "id"
        modernLanguageCode("ji") shouldBe "yi"
        modernLanguageCode("he") shouldBe "he"
        modernLanguageCode("en") shouldBe "en"
    }

    @Test
    fun `Hebrew and Indonesian voice locales resolve their directives`() {
        geminiAccentDirectiveFor(Locale.forLanguageTag("he-IL")) shouldBe
            "קרא/י את הטקסט הבא בעברית."
        geminiLanguageDirectiveFor(Locale.forLanguageTag("he-IL")) shouldBe "Speak in Hebrew."
        geminiLanguageDirectiveFor(Locale.forLanguageTag("id-ID")) shouldBe "Speak in Indonesian."
    }

    private companion object {
        /** The four sample bytes every canned response carries. */
        val SPEECH = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())

        /** A generateContent response carrying [audio] as its one inline part. */
        fun audioBody(mimeType: String, audio: ByteArray): String = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "inlineData": {
                      "mimeType": "$mimeType",
                      "data": "${Base64.getEncoder().encodeToString(audio)}"
                    }
                  }]
                }
              }]
            }
        """

        /** What Gemini 3.8 TTS returns: [SPEECH] in a 24 kHz WAV file. */
        val SUCCESS_BODY = audioBody("audio/wav", WavEncoder.encode(PcmAudio(bytes = SPEECH, sampleRate = 24_000)))

        /** The request's `speechMetadata.style`. */
        fun styleOf(requestBody: String): String =
            onlyPart(requestBody)["speechMetadata"]!!.jsonObject["style"]!!.jsonPrimitive.content

        /** The request's `generationConfig.speechConfig`, as JSON. */
        fun speechConfigOf(requestBody: String): JsonObject =
            Json.parseToJsonElement(requestBody).jsonObject["generationConfig"]!!
                .jsonObject["speechConfig"]!!.jsonObject

        /** The request's single content part, as JSON. */
        fun onlyPart(requestBody: String): JsonObject {
            val contents = Json.parseToJsonElement(requestBody).jsonObject["contents"]!!.jsonArray
            contents.size shouldBe 1
            val parts = contents[0].jsonObject["parts"]!!.jsonArray
            parts.size shouldBe 1
            return parts[0].jsonObject
        }
    }
}

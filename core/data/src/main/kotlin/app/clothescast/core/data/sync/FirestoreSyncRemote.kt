package app.clothescast.core.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Credentials for one Firestore REST request, scoped to the signed-in Firebase user. */
data class FirestoreAuth(
    val projectId: String,
    val uid: String,
    val idToken: String,
)

/** Outcome of acquiring Firebase credentials for a Firestore sync request. */
sealed interface FirestoreAuthResult {
    data object SignedOut : FirestoreAuthResult
    data class Ok(val auth: FirestoreAuth) : FirestoreAuthResult
    data class Failed(val offline: Boolean) : FirestoreAuthResult
}

/**
 * Per-user Cloud Firestore sync collection (`users/{uid}/sync/{fileId}`) over Firestore's REST API,
 * implementing [SyncRemote] so the [SyncRun] engine works unchanged
 * with no Android or Firebase SDK dependency.
 *
 * [auth] supplies the signed-in user's Firebase project ID, UID, and fresh ID token per request
 * (or null when signed out → [RemoteFailure.SignInNeeded]). [elapsed] is the device's monotonic clock
 * (`SystemClock.elapsedRealtime`) paired with Firestore's `Date` response header for [RemoteClock].
 * Never logs UID, ID token, document ID, or payload (which holds the user's synced settings).
 */
class FirestoreSyncRemote(
    private val http: HttpClient,
    private val auth: suspend () -> FirestoreAuth?,
    private val elapsed: () -> Long,
    private val warn: (String) -> Unit,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : SyncRemote {

    override suspend fun list(): RemoteResult<RemoteListing> = withContext(decodeDispatcher) { listPages() }

    private suspend fun listPages(): RemoteResult<RemoteListing> {
        val files = ArrayList<RemoteFile>()
        var clock: RemoteClock? = null
        var pageToken: String? = null
        repeat(MAX_PAGES) {
            val page = call("list", { credentials ->
                method = HttpMethod.Get
                url(collectionUrl(credentials))
                parameter("pageSize", PAGE_SIZE)
                parameter("mask.fieldPaths", FIELD_NAME)
                pageToken?.let { parameter("pageToken", it) }
            }) { response ->
                if (clock == null) clock = clockOf(response) ?: return@call null
                json.decodeFromString(DocumentListDto.serializer(), response.bodyAsText())
            }
            when (page) {
                is RemoteResult.Failed -> return page
                is RemoteResult.Ok -> {
                    for (doc in page.value.documents) {
                        val id = doc.name.substringAfterLast('/')
                        if (id.isEmpty()) continue
                        val fileName = doc.fields?.get(FIELD_NAME)?.stringValue ?: id
                        files += RemoteFile(id = id, name = fileName, modifiedTime = doc.updateTime)
                    }
                    pageToken = page.value.nextPageToken?.takeIf { it.isNotEmpty() }
                    if (pageToken == null) return RemoteResult.Ok(RemoteListing(files, checkNotNull(clock)))
                }
            }
        }
        warn("firestore list: more than $MAX_PAGES pages")
        return RemoteResult.Failed(RemoteFailure.Unreadable)
    }

    override suspend fun download(id: String): RemoteResult<String> =
        call("download", { credentials ->
            method = HttpMethod.Get
            url("${collectionUrl(credentials)}/${id.encodeURLPathPart()}")
        }) { response ->
            val doc = json.decodeFromString(DocumentDto.serializer(), response.bodyAsText())
            doc.fields?.get(FIELD_PAYLOAD)?.stringValue
        }

    override suspend fun create(name: String, text: String): RemoteResult<RemoteFile> = write(id = name, name = name, text = text, what = "create")

    override suspend fun update(id: String, text: String): RemoteResult<RemoteFile> = write(id = id, name = id, text = text, what = "update")

    override suspend fun delete(id: String): RemoteResult<Unit> {
        val result = call("delete", { credentials ->
            method = HttpMethod.Delete
            url("${collectionUrl(credentials)}/${id.encodeURLPathPart()}")
        }) { }
        return if (result == RemoteResult.Failed(RemoteFailure.NotFound)) RemoteResult.Ok(Unit) else result
    }

    /** Deletes every sync document under the signed-in user's collection (for account deletion). */
    suspend fun deleteAll(): RemoteResult<Unit> {
        val listing = when (val listed = list()) {
            is RemoteResult.Ok -> listed.value
            is RemoteResult.Failed -> return listed
        }
        for (file in listing.files) {
            val deleted = delete(file.id)
            if (deleted is RemoteResult.Failed) return deleted
        }
        return RemoteResult.Ok(Unit)
    }

    private suspend fun write(id: String, name: String, text: String, what: String): RemoteResult<RemoteFile> {
        val body = withContext(decodeDispatcher) {
            json.encodeToString(
                DocumentWriteDto.serializer(),
                DocumentWriteDto(
                    fields = mapOf(
                        FIELD_NAME to StringFieldDto(name),
                        FIELD_PAYLOAD to StringFieldDto(text),
                    ),
                ),
            )
        }
        return call(what, { credentials ->
            method = HttpMethod.Patch
            url("${collectionUrl(credentials)}/${id.encodeURLPathPart()}")
            setBody(TextContent(body, ContentType.Application.Json))
        }) { response ->
            val doc = json.decodeFromString(DocumentDto.serializer(), response.bodyAsText())
            val docId = doc.name.substringAfterLast('/').ifEmpty { id }
            val docName = doc.fields?.get(FIELD_NAME)?.stringValue ?: name
            RemoteFile(id = docId, name = docName, modifiedTime = doc.updateTime)
        }
    }

    private fun collectionUrl(credentials: FirestoreAuth): String =
        "$baseUrl/v1/projects/${credentials.projectId.encodeURLPathPart()}/databases/(default)/documents/users/${credentials.uid.encodeURLPathPart()}/sync"

    private suspend fun <T> call(
        what: String,
        setup: HttpRequestBuilder.(FirestoreAuth) -> Unit,
        read: suspend (HttpResponse) -> T?,
    ): RemoteResult<T> {
        val credentials = auth() ?: return RemoteResult.Failed(RemoteFailure.SignInNeeded)
        val response = try {
            http.request {
                setup(this, credentials)
                header(HttpHeaders.Authorization, "Bearer ${credentials.idToken}")
                expectSuccess = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            warn("firestore $what failed (${e.javaClass.simpleName}${framesOf(e)})")
            return RemoteResult.Failed(RemoteFailure.Offline)
        }
        if (!response.status.isSuccess()) {
            val failure = failureOf(response.status)
            warn("firestore $what: HTTP ${response.status.value} ($failure)")
            return RemoteResult.Failed(failure)
        }
        return try {
            withContext(decodeDispatcher) { read(response) }?.let { RemoteResult.Ok(it) }
                ?: run {
                    warn("firestore $what: answer missing required fields")
                    RemoteResult.Failed(RemoteFailure.Unreadable)
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            warn("firestore $what: answer cut off (${e.javaClass.simpleName}${framesOf(e)})")
            RemoteResult.Failed(RemoteFailure.Offline)
        } catch (e: SerializationException) {
            warn("firestore $what: answer unreadable (${e.javaClass.simpleName}${framesOf(e)})")
            RemoteResult.Failed(RemoteFailure.Unreadable)
        } catch (e: IllegalArgumentException) {
            warn("firestore $what: answer unreadable (${e.javaClass.simpleName}${framesOf(e)})")
            RemoteResult.Failed(RemoteFailure.Unreadable)
        }
    }

    private fun clockOf(response: HttpResponse): RemoteClock? {
        val date = response.headers[HttpHeaders.Date] ?: return null
        val millis = try {
            ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        } catch (e: DateTimeParseException) {
            warn("firestore: Date unreadable (${e.javaClass.simpleName}${framesOf(e)})")
            return null
        }
        return RemoteClock(millis, elapsed())
    }

    private fun failureOf(status: HttpStatusCode): RemoteFailure = when (status) {
        HttpStatusCode.Unauthorized -> RemoteFailure.SignInNeeded
        HttpStatusCode.NotFound -> RemoteFailure.NotFound
        HttpStatusCode.TooManyRequests -> RemoteFailure.RateLimited
        else -> RemoteFailure.Refused(status.value)
    }

    private fun framesOf(e: Exception): String = e.stackTrace.take(STACK_FRAMES).joinToString("") { " at $it" }

    @Serializable
    private data class DocumentListDto(
        val documents: List<DocumentDto> = emptyList(),
        val nextPageToken: String? = null,
    )

    @Serializable
    private data class DocumentDto(
        val name: String = "",
        val fields: Map<String, StringFieldDto>? = null,
        val updateTime: String = "",
    )

    @Serializable
    private data class DocumentWriteDto(
        val fields: Map<String, StringFieldDto>,
    )

    @Serializable
    private data class StringFieldDto(
        val stringValue: String? = null,
    )

    companion object {
        const val DEFAULT_BASE_URL = "https://firestore.googleapis.com"
        private const val FIELD_NAME = "name"
        private const val FIELD_PAYLOAD = "payload"
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 20
        private const val STACK_FRAMES = 3
        private val json = Json { ignoreUnknownKeys = true }
    }
}

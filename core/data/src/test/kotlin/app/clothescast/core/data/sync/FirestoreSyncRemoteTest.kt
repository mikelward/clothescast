package app.clothescast.core.data.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FirestoreSyncRemoteTest {
    private val auth = FirestoreAuth(projectId = "clothescast-test", uid = "uid-secret-123", idToken = "tok-secret-456")
    private val warnings = mutableListOf<String>()

    private fun jsonHeaders(date: String? = "Fri, 11 Dec 2026 10:00:00 GMT") = buildMap {
        put(HttpHeaders.ContentType, listOf(ContentType.Application.Json.toString()))
        if (date != null) put(HttpHeaders.Date, listOf(date))
    }.let { headersOf(*it.entries.map { (k, v) -> k to v }.toTypedArray()) }

    @Test
    fun `list paginates documents and parses Firestore clock`() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer ${auth.idToken}", request.headers[HttpHeaders.Authorization])
            assertEquals(HttpMethod.Get, request.method)
            requests += request.url.toString()
            val body = if (request.url.parameters["pageToken"] == null) {
                """
                {
                  "documents": [
                    {
                      "name": "projects/clothescast-test/databases/(default)/documents/users/uid-secret-123/sync/device-a.json",
                      "fields": { "name": { "stringValue": "device-a.json" } },
                      "updateTime": "2026-12-11T09:59:00Z"
                    }
                  ],
                  "nextPageToken": "page-2"
                }
                """.trimIndent()
            } else {
                """
                {
                  "documents": [
                    {
                      "name": "projects/clothescast-test/databases/(default)/documents/users/uid-secret-123/sync/device-b.json",
                      "fields": { "name": { "stringValue": "device-b.json" } },
                      "updateTime": "2026-12-11T10:00:00Z"
                    }
                  ]
                }
                """.trimIndent()
            }
            respond(body, HttpStatusCode.OK, jsonHeaders())
        })
        val store = FirestoreSyncRemote(client, auth = { auth }, elapsed = { 5_000L }, warn = { warnings += it })
        val result = store.list() as RemoteResult.Ok
        assertEquals(2, requests.size)
        assertEquals(
            listOf(
                RemoteFile("device-a.json", "device-a.json", "2026-12-11T09:59:00Z"),
                RemoteFile("device-b.json", "device-b.json", "2026-12-11T10:00:00Z"),
            ),
            result.value.files,
        )
        assertEquals(5_000L, result.value.clock.elapsedAtAnswer)
        assertTrue(result.value.clock.driveMillis > 0L)
    }

    @Test
    fun `list handles empty collection response`() = runTest {
        val client = HttpClient(MockEngine { respond("{}", HttpStatusCode.OK, jsonHeaders()) })
        val store = FirestoreSyncRemote(client, auth = { auth }, elapsed = { 1_000L }, warn = { warnings += it })
        val result = store.list() as RemoteResult.Ok
        assertTrue(result.value.files.isEmpty())
    }

    @Test
    fun `create, update, download, and deleteAll round-trip`() = runTest {
        val deletedPaths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            when {
                request.method == HttpMethod.Patch -> respond(
                    """
                    {
                      "name": "projects/clothescast-test/databases/(default)/documents/users/uid-secret-123/sync/device-a.json",
                      "fields": { "name": { "stringValue": "device-a.json" }, "payload": { "stringValue": "{\"v\":1}" } },
                      "updateTime": "2026-12-11T10:01:00Z"
                    }
                    """.trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders(),
                )
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("/sync/device-a.json") -> respond(
                    """
                    {
                      "name": "projects/clothescast-test/databases/(default)/documents/users/uid-secret-123/sync/device-a.json",
                      "fields": { "name": { "stringValue": "device-a.json" }, "payload": { "stringValue": "{\"v\":1}" } },
                      "updateTime": "2026-12-11T10:01:00Z"
                    }
                    """.trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders(),
                )
                request.method == HttpMethod.Get -> respond(
                    """
                    {
                      "documents": [
                        {
                          "name": "projects/clothescast-test/databases/(default)/documents/users/uid-secret-123/sync/device-a.json",
                          "fields": { "name": { "stringValue": "device-a.json" } },
                          "updateTime": "2026-12-11T10:01:00Z"
                        }
                      ]
                    }
                    """.trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders(),
                )
                request.method == HttpMethod.Delete -> {
                    deletedPaths += request.url.encodedPath
                    respond("{}", HttpStatusCode.OK, jsonHeaders())
                }
                else -> error("unexpected ${request.method} ${request.url}")
            }
        })
        val store = FirestoreSyncRemote(client, auth = { auth }, elapsed = { 1_000L }, warn = { warnings += it })
        val created = store.create("device-a.json", "{\"v\":1}") as RemoteResult.Ok
        assertEquals(RemoteFile("device-a.json", "device-a.json", "2026-12-11T10:01:00Z"), created.value)

        val downloaded = store.download("device-a.json") as RemoteResult.Ok
        assertEquals("{\"v\":1}", downloaded.value)

        assertEquals(RemoteResult.Ok(Unit), store.deleteAll())
        assertEquals(1, deletedPaths.size)
        assertTrue(deletedPaths.single().endsWith("/sync/device-a.json"))
    }

    @Test
    fun `maps auth, rate limit, offline, and never logs secrets`() = runTest {
        val noAuthStore = FirestoreSyncRemote(
            HttpClient(MockEngine { error("should not call network") }),
            auth = { null },
            elapsed = { 0L },
            warn = { warnings += it },
        )
        assertEquals(RemoteResult.Failed(RemoteFailure.SignInNeeded), noAuthStore.list())

        val offlineStore = FirestoreSyncRemote(
            HttpClient(MockEngine { throw IOException("boom uid-secret-123 tok-secret-456") }),
            auth = { auth },
            elapsed = { 0L },
            warn = { warnings += it },
        )
        assertEquals(RemoteResult.Failed(RemoteFailure.Offline), offlineStore.list())
        assertTrue(warnings.isNotEmpty())
        assertFalse(warnings.any { it.contains("uid-secret-123") || it.contains("tok-secret-456") })

        val throttledStore = FirestoreSyncRemote(
            HttpClient(MockEngine { respond("{}", HttpStatusCode.TooManyRequests, jsonHeaders()) }),
            auth = { auth },
            elapsed = { 0L },
            warn = { warnings += it },
        )
        assertEquals(RemoteResult.Failed(RemoteFailure.RateLimited), throttledStore.list())

        val notFoundDelete = FirestoreSyncRemote(
            HttpClient(MockEngine { respond("{}", HttpStatusCode.NotFound, jsonHeaders()) }),
            auth = { auth },
            elapsed = { 0L },
            warn = { warnings += it },
        )
        assertEquals(RemoteResult.Ok(Unit), notFoundDelete.delete("device-gone.json"))
    }
}

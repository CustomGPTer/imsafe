// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What happened when we asked Google for permission to use Drive. */
sealed class AuthOutcome {
    data class Token(val accessToken: String) : AuthOutcome()
    data class NeedsUser(val intent: PendingIntent) : AuthOutcome()
    data class Unavailable(val reason: String) : AuthOutcome()
}

class DriveHttpException(val code: Int, message: String) : IOException(message)

object DriveClient {
    const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val FOLDER_NAME = "ImSafe photos"
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .build()

    /** Works without any screen when the user has already said yes. */
    suspend fun authorize(context: Context): AuthOutcome = try {
        val result = Identity.getAuthorizationClient(context).authorize(request()).await()
        outcome(result)
    } catch (e: ApiException) {
        AuthOutcome.Unavailable(explain(e.statusCode))
    } catch (e: Exception) {
        AuthOutcome.Unavailable(e.message ?: "Google sign-in isn't available on this phone")
    }

    fun resultFromIntent(context: Context, data: Intent?): AuthOutcome = try {
        outcome(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
    } catch (e: ApiException) {
        AuthOutcome.Unavailable(explain(e.statusCode))
    }

    private fun outcome(result: AuthorizationResult): AuthOutcome {
        val pending = result.pendingIntent
        return when {
            result.hasResolution() && pending != null -> AuthOutcome.NeedsUser(pending)
            !result.accessToken.isNullOrEmpty() -> AuthOutcome.Token(result.accessToken!!)
            else -> AuthOutcome.Unavailable("Google didn't give access to Drive")
        }
    }

    private fun explain(code: Int): String = when (code) {
        10 -> "Google Drive isn't set up for this version of ImSafe yet"
        7 -> "No internet connection"
        16 -> "Sign-in was cancelled"
        else -> "Google sign-in failed (code $code)"
    }

    suspend fun forgetToken(context: Context, token: String) = withContext(Dispatchers.IO) {
        try {
            GoogleAuthUtil.clearToken(context, token)
        } catch (_: Exception) {
        }
    }

    /** Takes back the permission at Google's end. */
    suspend fun revoke(token: String) = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://oauth2.googleapis.com/revoke")
                .post("token=$token".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()
            http.newCall(req).execute().close()
        } catch (_: Exception) {
        }
    }

    private fun call(req: Request): JsonObject {
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw DriveHttpException(resp.code, "Drive replied ${resp.code}")
            return if (body.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(body).jsonObject
        }
    }

    private fun authed(token: String) = Request.Builder().header("Authorization", "Bearer $token")

    suspend fun accountEmail(token: String): String? = withContext(Dispatchers.IO) {
        try {
            val o = call(authed(token).url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)").get().build())
            o["user"]?.jsonObject?.get("emailAddress")?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    /** Finds our folder, or makes a new one if it was deleted. */
    suspend fun ensureFolder(token: String, knownId: String?): String = withContext(Dispatchers.IO) {
        if (knownId != null) {
            try {
                val o = call(authed(token).url("https://www.googleapis.com/drive/v3/files/$knownId?fields=id,trashed").get().build())
                val trashed = o["trashed"]?.jsonPrimitive?.booleanOrNull == true
                if (!trashed) return@withContext knownId
            } catch (e: DriveHttpException) {
                if (e.code != 404) throw e
            }
        }
        val meta = """{"name":"$FOLDER_NAME","mimeType":"application/vnd.google-apps.folder"}"""
        val o = call(
            authed(token).url("https://www.googleapis.com/drive/v3/files?fields=id")
                .post(meta.toRequestBody("application/json; charset=utf-8".toMediaType())).build(),
        )
        o["id"]?.jsonPrimitive?.content ?: throw IOException("Drive didn't return a folder")
    }

    data class Uploaded(val id: String, val link: String?)

    /** Uploads a JPEG into our folder. */
    suspend fun uploadPhoto(token: String, folderId: String, name: String, jpeg: ByteArray): Uploaded =
        withContext(Dispatchers.IO) {
            val safeName = name.replace("\"", "'")
            val meta = """{"name":"$safeName","parents":["$folderId"],"mimeType":"image/jpeg"}"""
            val body = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(meta.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addPart(jpeg.toRequestBody("image/jpeg".toMediaType()))
                .build()
            val o = call(
                authed(token).url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,webViewLink")
                    .post(body).build(),
            )
            val id = o["id"]?.jsonPrimitive?.content ?: throw IOException("Drive didn't return the photo")
            Uploaded(id, o["webViewLink"]?.jsonPrimitive?.content)
        }

    /** Lets anyone with the link view the photo, and returns the link. */
    suspend fun shareByLink(token: String, fileId: String, knownLink: String?): String = withContext(Dispatchers.IO) {
        val perm = """{"role":"reader","type":"anyone"}"""
        call(
            authed(token).url("https://www.googleapis.com/drive/v3/files/$fileId/permissions?fields=id")
                .post(perm.toRequestBody("application/json; charset=utf-8".toMediaType())).build(),
        )
        knownLink ?: "https://drive.google.com/file/d/$fileId/view"
    }
}

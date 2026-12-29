package echo.music.iad1tya.social

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import dagger.hilt.android.qualifiers.ApplicationContext
import echo.music.iad1tya.BuildConfig
import java.net.URLEncoder
import java.time.Instant
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Supabase REST + Auth + Realtime implementation of Dande Music's social, friends, live presence,
 * and direct messaging layer using existing OkHttp and kotlinx.serialization (no extra SDK deps).
 */
@Singleton
class SocialRepository
@Inject
constructor(
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val TAG = "SupabaseSocial"
    private const val PREFS_NAME = "dande_supabase_social"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_USER_ID = "user_id"
    private const val PREFIX_ROOM_INVITE = "__DANDE_INVITE__:"
    private const val PREFIX_TRACK_SHARE = "__DANDE_TRACK__:"
    private const val HEARTBEAT_INTERVAL_MS = 25_000L
    private const val POLL_FALLBACK_MS = 20_000L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }

  private val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/')
  private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
  }

  private val okHttp =
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .writeTimeout(20, TimeUnit.SECONDS)
      .pingInterval(25, TimeUnit.SECONDS)
      .build()

  @Volatile private var accessToken: String? = prefs.getString(KEY_ACCESS_TOKEN, null)
  @Volatile private var refreshToken: String? = prefs.getString(KEY_REFRESH_TOKEN, null)
  @Volatile private var userId: String? = prefs.getString(KEY_USER_ID, null)

  val currentUid: String?
    get() = userId?.takeIf { it.isNotBlank() }

  private val _incomingMessages =
    MutableSharedFlow<IncomingDirectMessage>(
      extraBufferCapacity = 32,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
  val incomingMessages: SharedFlow<IncomingDirectMessage> = _incomingMessages.asSharedFlow()

  private val _realtimeRefresh =
    MutableSharedFlow<String>(
      extraBufferCapacity = 64,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

  private val refCounter = AtomicLong(1L)
  private val realtimeLock = Any()
  @Volatile private var realtimeSocket: WebSocket? = null
  private var heartbeatJob: Job? = null
  private var reconnectJob: Job? = null
  private val profileCache = java.util.concurrent.ConcurrentHashMap<String, SocialUser>()

  init {
    if (!currentUid.isNullOrBlank() && !accessToken.isNullOrBlank()) {
      connectRealtime()
    }
  }

  // ---------------- Session Persistence ----------------

  private fun saveSession(token: String, refresh: String?, uid: String) {
    accessToken = token
    refreshToken = refresh
    userId = uid
    prefs
      .edit()
      .putString(KEY_ACCESS_TOKEN, token)
      .putString(KEY_REFRESH_TOKEN, refresh)
      .putString(KEY_USER_ID, uid)
      .apply()
  }

  private fun clearSession() {
    accessToken = null
    refreshToken = null
    userId = null
    profileCache.clear()
    prefs.edit().clear().apply()
  }

  // ---------------- Auth ----------------

  suspend fun signInAnonymously(): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val existingUid = currentUid
        val existingToken = accessToken
        if (!existingUid.isNullOrBlank() && !existingToken.isNullOrBlank()) {
          connectRealtime()
          return@runCatching existingUid
        }
        val req =
          Request.Builder()
            .url("$baseUrl/auth/v1/signup")
            .header("apikey", anonKey)
            .header("Content-Type", "application/json")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        okHttp.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Supabase anonymous signup failed (${resp.code}): $body")
          }
          val root = json.parseToJsonElement(body).jsonObject
          val token = root["access_token"]?.jsonPrimitive?.contentOrNull
            ?: error("Missing access_token in signup response")
          val refresh = root["refresh_token"]?.jsonPrimitive?.contentOrNull
          val uid = root["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
            ?: error("Missing user.id in signup response")
          saveSession(token, refresh, uid)
          connectRealtime()
          uid
        }
      }
    }

  suspend fun signInWithGoogleIdToken(idToken: String): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val payload =
          buildJsonObject {
            put("provider", "google")
            put("id_token", idToken)
          }.toString()
        val req =
          Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=id_token")
            .header("apikey", anonKey)
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        okHttp.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Supabase Google sign-in failed (${resp.code}): $body")
          }
          val root = json.parseToJsonElement(body).jsonObject
          val token = root["access_token"]?.jsonPrimitive?.contentOrNull
            ?: error("Missing access_token")
          val refresh = root["refresh_token"]?.jsonPrimitive?.contentOrNull
          val uid = root["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
            ?: error("Missing user.id")
          saveSession(token, refresh, uid)
          connectRealtime()
          uid
        }
      }
    }

  private fun refreshAccessTokenSync(): Boolean {
    val rt = refreshToken ?: return false
    return runCatching {
      val payload = buildJsonObject { put("refresh_token", rt) }.toString()
      val req =
        Request.Builder()
          .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
          .header("apikey", anonKey)
          .header("Content-Type", "application/json")
          .post(payload.toRequestBody(JSON_MEDIA_TYPE))
          .build()
      okHttp.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use false
        val body = resp.body?.string().orEmpty()
        val root = json.parseToJsonElement(body).jsonObject
        val newToken = root["access_token"]?.jsonPrimitive?.contentOrNull ?: return@use false
        val newRefresh = root["refresh_token"]?.jsonPrimitive?.contentOrNull ?: rt
        val uid = root["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull ?: userId ?: return@use false
        saveSession(newToken, newRefresh, uid)
        true
      }
    }.getOrDefault(false)
  }

  fun signOut() {
    disconnectRealtime()
    clearSession()
  }

  // ---------------- Authenticated REST helper ----------------

  private fun executeRest(
    method: String,
    pathWithQuery: String,
    bodyJson: String? = null,
    prefer: String? = null,
    retried: Boolean = false,
  ): Pair<Int, String> {
    val token = accessToken ?: anonKey
    val builder =
      Request.Builder()
        .url("$baseUrl/rest/v1/$pathWithQuery")
        .header("apikey", anonKey)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
    if (prefer != null) {
      builder.header("Prefer", prefer)
    }
    when (method) {
      "GET" -> builder.get()
      "POST" -> builder.post((bodyJson ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
      "PATCH" -> builder.patch((bodyJson ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
      "DELETE" -> builder.delete()
      else -> error("Unsupported HTTP method: $method")
    }
    okHttp.newCall(builder.build()).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (resp.code == 401 && !retried && refreshAccessTokenSync()) {
        return executeRest(method, pathWithQuery, bodyJson, prefer, retried = true)
      }
      return resp.code to body
    }
  }

  private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

  internal fun currentUidForModule(): String? = currentUid

  internal fun executeRestForModule(
    method: String,
    pathWithQuery: String,
    bodyJson: String? = null,
    prefer: String? = null,
  ): Pair<Int, String> = executeRest(method, pathWithQuery, bodyJson, prefer)

  private val soulmatesRepo: MusicSoulmatesRepository by lazy {
    MusicSoulmatesRepository(
      prefs = SharedPreferencesSoulmatesPrefsStore(context),
      transport =
        object : TasteSnapshotTransport {
          override fun currentUserId(): String? = currentUid

          override fun executeRest(
            method: String,
            pathWithQuery: String,
            bodyJson: String?,
            prefer: String?,
          ): Pair<Int, String> = this@SocialRepository.executeRest(method, pathWithQuery, bodyJson, prefer)
        },
    )
  }

  fun isSoulmatesOptedIn(): Boolean = soulmatesRepo.isOptedIn

  fun isSoulmatesPendingDeletion(): Boolean = soulmatesRepo.isPendingRemoteDeletion

  suspend fun optInSoulmates(): Unit =
    withContext(Dispatchers.IO) { soulmatesRepo.optInLocalOnly() }

  suspend fun optOutSoulmates(): OptOutOutcome =
    withContext(Dispatchers.IO) { soulmatesRepo.optOutAndDeleteRemote() }

  suspend fun retrySoulmatesDeletionIfNeeded(): OptOutOutcome? =
    withContext(Dispatchers.IO) { soulmatesRepo.retryPendingDeletionIfNeeded() }

  suspend fun fetchFriendTasteSnapshot(friendUid: String): SnapshotLoadResult =
    withContext(Dispatchers.IO) { soulmatesRepo.fetchFriendSnapshot(friendUid) }

  suspend fun uploadTasteSnapshotIfAllowed(snapshot: MusicTasteSnapshot): SnapshotUploadResult =
    withContext(Dispatchers.IO) { soulmatesRepo.uploadSnapshotIfAllowed(snapshot) }

  /**
   * Deletes the authenticated user's social data from Supabase (`profiles` cascade removes
   * `friendships`, `direct_messages`, `music_statuses`, and `friend_taste_snapshots`), disconnects
   * Realtime, and clears local auth session tokens.
   *
   * Note: Deleting the underlying `auth.users` row requires a server-side `delete_own_account`
   * RPC / Edge Function because `service_role` credentials must never be embedded in Android.
   */
  suspend fun deleteMySocialData(): Result<Unit> =
    withContext(Dispatchers.IO) {
      val uid = currentUid ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
      try {
        // Best-effort fail-safe opt-out & cleanup of optional Phase 2/3 tables (may return 404 if unapplied).
        runCatching { soulmatesRepo.optOutAndDeleteRemote() }
        runCatching { executeRest("DELETE", "music_statuses?user_id=eq.${enc(uid)}") }

        // Delete owner's profile row (ON DELETE CASCADE removes friendships & direct_messages).
        val (code, body) = executeRest("DELETE", "profiles?id=eq.${enc(uid)}")
        if (code !in 200..299 && code != 404) {
          return@withContext Result.failure(
            IllegalStateException("Could not delete profile (HTTP $code): ${body.take(120)}"),
          )
        }
        disconnectRealtime()
        clearSession()
        Result.success(Unit)
      } catch (t: Throwable) {
        Result.failure(IllegalStateException(t.message ?: "Failed to delete social data", t))
      }
    }

  // ---------------- Friendship Together Hours (public.friendship_together_hours) ----------------

  private val friendshipTogetherRepo: FriendshipTogetherHoursRepository by lazy {
    FriendshipTogetherHoursRepository(
      outbox = SharedPreferencesTogetherSegmentOutboxStore(context),
      transport =
        object : TogetherHoursRpcTransport {
          override fun currentUserId(): String? = currentUid

          override fun executeRest(
            method: String,
            pathWithQuery: String,
            bodyJson: String?,
            prefer: String?,
          ): Pair<Int, String> = this@SocialRepository.executeRest(method, pathWithQuery, bodyJson, prefer)
        },
    )
  }

  fun enqueueTogetherSegment(
    segmentId: String,
    friendUid: String,
    roomCode: String,
    endedAtEpochMs: Long,
    durationMs: Long,
  ) {
    friendshipTogetherRepo.enqueueDuration(
      friendUid = friendUid,
      roomCode = roomCode,
      endedAtEpochMs = endedAtEpochMs,
      durationMs = durationMs,
      explicitSegmentId = segmentId,
    )
    _realtimeRefresh.tryEmit("friendship_together_hours")
  }

  suspend fun flushPendingTogetherSegments(): Int =
    withContext(Dispatchers.IO) {
      val acked = friendshipTogetherRepo.flushPendingSegments()
      if (acked > 0) _realtimeRefresh.tryEmit("friendship_together_hours")
      acked
    }

  suspend fun fetchFriendshipTogetherTotals(): TogetherTotalsLoadResult =
    withContext(Dispatchers.IO) {
      friendshipTogetherRepo.flushPendingSegments()
      friendshipTogetherRepo.fetchAllFriendTotals()
    }

  fun observeFriendshipTogetherTotals(): Flow<TogetherTotalsLoadResult> =
    observeTableFlow("friendship_together_hours", "friendships") { fetchFriendshipTogetherTotals() }

  // ---------------- Profiles ----------------

  suspend fun getUser(uid: String): SocialUser? =
    withContext(Dispatchers.IO) {
      runCatching {
        val (code, body) = executeRest("GET", "profiles?id=eq.${enc(uid)}&select=*&limit=1")
        if (code !in 200..299) return@runCatching null
        val arr = json.parseToJsonElement(body).jsonArray
        arr.firstOrNull()?.jsonObject?.toSocialUser()?.also { profileCache[it.uid] = it }
      }.getOrNull()
    }

  fun observeUser(uid: String): Flow<SocialUser?> =
    observeTableFlow("profiles") { getUser(uid) }

  suspend fun isHandleAvailable(rawHandle: String, excludeUid: String? = null): Boolean =
    withContext(Dispatchers.IO) {
      val handle = normalizeHandle(rawHandle)
      if (handle.length < 3) return@withContext false
      val (code, body) =
        executeRest("GET", "profiles?username=eq.${enc(handle)}&select=id&limit=2")
      if (code !in 200..299) return@withContext false
      val arr = json.parseToJsonElement(body).jsonArray
      arr.none { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull != excludeUid }
    }

  suspend fun createOrCompleteProfile(
    rawHandle: String,
    displayName: String,
    photoUrl: String? = null,
  ): Result<SocialUser> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uid = currentUid ?: error("Not signed in")
        val handle = normalizeHandle(rawHandle)
        val cleanName = displayName.trim()
        require(handle.length >= 3) { "Handle must be at least 3 characters" }
        require(cleanName.isNotBlank()) { "Display name cannot be empty" }
        if (!isHandleAvailable(handle, excludeUid = uid)) {
          error("@$handle is already taken")
        }
        val friendCode = generateFriendCode(uid)
        val body =
          buildJsonObject {
            put("id", uid)
            put("username", handle)
            put("display_name", cleanName)
            photoUrl?.let { put("avatar_url", it) }
            put("friend_code", friendCode)
            put("last_seen", Instant.now().toString())
          }.toString()
        val (code, respBody) =
          executeRest(
            method = "POST",
            pathWithQuery = "profiles?on_conflict=id",
            bodyJson = body,
            prefer = "resolution=merge-duplicates,return=representation",
          )
        if (code !in 200..299) {
          error("Could not save profile ($code): $respBody")
        }
        val user =
          json.parseToJsonElement(respBody).jsonArray.firstOrNull()?.jsonObject?.toSocialUser()
            ?: SocialUser(
              uid = uid,
              handle = handle,
              displayName = cleanName,
              photoUrl = photoUrl,
              friendCode = friendCode,
              isOnline = true,
            )
        profileCache[uid] = user
        _realtimeRefresh.tryEmit("profiles")
        user
      }
    }

  suspend fun updateProfile(rawHandle: String, displayName: String): Result<SocialUser> =
    createOrCompleteProfile(rawHandle, displayName)

  suspend fun setOnlineStatus(isOnline: Boolean) {
    if (!isOnline) {
      markOffline()
    } else {
      heartbeatPresence()
    }
  }

  suspend fun heartbeatPresence() =
    withContext(Dispatchers.IO) {
      val uid = currentUid ?: return@withContext
      runCatching {
        val body =
          buildJsonObject { put("last_seen", Instant.now().toString()) }.toString()
        executeRest("PATCH", "profiles?id=eq.${enc(uid)}", bodyJson = body)
      }
    }

  suspend fun markOffline() =
    withContext(Dispatchers.IO) {
      val uid = currentUid ?: return@withContext
      runCatching {
        val body =
          buildJsonObject {
            put("is_playing", false)
            put("last_seen", Instant.now().minusSeconds(600).toString())
          }.toString()
        executeRest("PATCH", "profiles?id=eq.${enc(uid)}", bodyJson = body)
      }
    }

  suspend fun updateCurrentTrack(track: SocialTrack?) {
    updatePresence(
      isPlaying = track != null,
      songTitle = track?.title.orEmpty(),
      artist = track?.artist.orEmpty(),
      thumbnailUrl = track?.thumbnailUrl.orEmpty(),
      videoId = track?.videoId,
      roomCode = null,
    )
  }

  suspend fun updatePresence(
    isPlaying: Boolean,
    songTitle: String,
    artist: String,
    thumbnailUrl: String,
    videoId: String?,
    roomCode: String?,
  ) =
    withContext(Dispatchers.IO) {
      val uid = currentUid ?: return@withContext
      runCatching {
        val body =
          buildJsonObject {
            put("is_playing", isPlaying)
            put("song_title", songTitle)
            put("artist", artist)
            put("thumbnail_url", thumbnailUrl)
            put("video_id", videoId.orEmpty())
            if (!roomCode.isNullOrBlank()) {
              put("room_code", roomCode)
            } else {
              put("room_code", JsonNull)
            }
            put("last_seen", Instant.now().toString())
          }.toString()
        executeRest("PATCH", "profiles?id=eq.${enc(uid)}", bodyJson = body)
      }
    }

  // ---------------- Search & Friendships ----------------

  suspend fun searchUsersByHandle(rawQuery: String): List<SocialUser> =
    withContext(Dispatchers.IO) {
      val trimmed = rawQuery.trim()
      val prefix = normalizeHandle(trimmed)
      val upperCode = trimmed.uppercase()
      if (prefix.isEmpty() && upperCode.isEmpty()) return@withContext emptyList()
      val myUid = currentUid
      val results = linkedMapOf<String, SocialUser>()

      if (prefix.isNotEmpty()) {
        val (code, body) =
          executeRest(
            "GET",
            "profiles?username=ilike.${enc("$prefix*")}&select=*&limit=20",
          )
        if (code in 200..299) {
          json.parseToJsonElement(body).jsonArray.forEach { el ->
            val u = el.jsonObject.toSocialUser()
            if (u.uid != myUid) {
              profileCache[u.uid] = u
              results[u.uid] = u
            }
          }
        }
      }
      if (upperCode.length == 6 && upperCode.all { it.isLetterOrDigit() }) {
        val (code, body) =
          executeRest("GET", "profiles?friend_code=eq.${enc(upperCode)}&select=*&limit=5")
        if (code in 200..299) {
          json.parseToJsonElement(body).jsonArray.forEach { el ->
            val u = el.jsonObject.toSocialUser()
            if (u.uid != myUid) {
              profileCache[u.uid] = u
              results[u.uid] = u
            }
          }
        }
      }
      results.values.toList()
    }

  suspend fun sendFriendRequest(toUser: SocialUser): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uid = currentUid ?: error("Not signed in")
        require(toUser.uid != uid) { "You cannot add yourself" }
        val body =
          buildJsonObject {
            put("requester_id", uid)
            put("addressee_id", toUser.uid)
            put("status", "pending")
          }.toString()
        val (code, respBody) =
          executeRest(
            method = "POST",
            pathWithQuery = "friendships?on_conflict=requester_id,addressee_id",
            bodyJson = body,
            prefer = "resolution=ignore-duplicates,return=minimal",
          )
        if (code !in 200..299) {
          error("Could not send request ($code): $respBody")
        }
        _realtimeRefresh.tryEmit("friendships")
        Unit
      }
    }

  private suspend fun fetchProfilesByIds(ids: Collection<String>): Map<String, SocialUser> {
    if (ids.isEmpty()) return emptyMap()
    val inList = ids.distinct().joinToString(",")
    val (code, body) = executeRest("GET", "profiles?id=in.($inList)&select=*")
    if (code !in 200..299) return profileCache
    val map = mutableMapOf<String, SocialUser>()
    json.parseToJsonElement(body).jsonArray.forEach { el ->
      val u = el.jsonObject.toSocialUser()
      profileCache[u.uid] = u
      map[u.uid] = u
    }
    return map
  }

  private suspend fun loadIncomingRequests(uid: String): List<FriendRequest> {
    val (code, body) =
      executeRest(
        "GET",
        "friendships?addressee_id=eq.${enc(uid)}&status=eq.pending&select=*&order=created_at.desc",
      )
    if (code !in 200..299) return emptyList()
    val rows = json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
    val requesterIds = rows.mapNotNull { it["requester_id"]?.jsonPrimitive?.contentOrNull }
    val profiles = fetchProfilesByIds(requesterIds)
    return rows.mapNotNull { row ->
      val reqId = row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
      val fromUid = row["requester_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
      val profile = profiles[fromUid] ?: profileCache[fromUid]
      FriendRequest(
        requestId = reqId,
        fromUid = fromUid,
        fromHandle = profile?.handle.orEmpty(),
        fromName = profile?.displayName.orEmpty().ifBlank { profile?.handle.orEmpty() },
        toUid = uid,
        status = FriendRequest.STATUS_PENDING,
        createdAt = row["created_at"]?.jsonPrimitive?.contentOrNull?.toFirebaseTimestamp(),
      )
    }
  }

  fun observeIncomingRequests(uid: String): Flow<List<FriendRequest>> =
    observeTableFlow("friendships") { loadIncomingRequests(uid) }

  suspend fun acceptFriendRequest(request: FriendRequest): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val body = buildJsonObject { put("status", "accepted") }.toString()
        val (code, respBody) =
          executeRest("PATCH", "friendships?id=eq.${enc(request.requestId)}", bodyJson = body)
        if (code !in 200..299) {
          error("Could not accept request ($code): $respBody")
        }
        _realtimeRefresh.tryEmit("friendships")
        Unit
      }
    }

  suspend fun declineFriendRequest(requestId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val (code, respBody) =
          executeRest("DELETE", "friendships?id=eq.${enc(requestId)}")
        if (code !in 200..299) {
          error("Could not decline request ($code): $respBody")
        }
        _realtimeRefresh.tryEmit("friendships")
        Unit
      }
    }

  private suspend fun loadFriends(uid: String): List<FriendEntry> {
    val filter = "or=(requester_id.eq.${enc(uid)},addressee_id.eq.${enc(uid)})&status=eq.accepted&select=*"
    val (code, body) = executeRest("GET", "friendships?$filter")
    if (code !in 200..299) return emptyList()
    val rows = json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
    val friendIds =
      rows.mapNotNull { row ->
        val reqId = row["requester_id"]?.jsonPrimitive?.contentOrNull
        val addId = row["addressee_id"]?.jsonPrimitive?.contentOrNull
        if (reqId == uid) addId else reqId
      }.distinct()
    val profiles = fetchProfilesByIds(friendIds)
    return friendIds
      .map { fUid ->
        val p = profiles[fUid] ?: profileCache[fUid]
        FriendEntry(
          friendUid = fUid,
          handle = p?.handle.orEmpty(),
          displayName = p?.displayName.orEmpty().ifBlank { p?.handle.orEmpty() },
          friendCode = p?.friendCode.orEmpty(),
          isOnline = p?.isOnline ?: false,
          isPlaying = p?.isPlaying ?: false,
          songTitle = p?.songTitle.orEmpty(),
          artist = p?.artist.orEmpty(),
          thumbnailUrl = p?.thumbnailUrl.orEmpty(),
          roomCode = p?.roomCode,
          updatedAt = p?.updatedAt ?: 0L,
          currentTrack = p?.currentTrack,
        )
      }
      .sortedWith(
        compareByDescending<FriendEntry> { it.isActivelyListening }
          .thenByDescending { !it.roomCode.isNullOrBlank() }
          .thenByDescending { it.isActuallyOnline },
      )
  }

  fun observeFriends(uid: String): Flow<List<FriendEntry>> =
    observeTableFlow("friendships", "profiles") { loadFriends(uid) }

  // ---------------- Friends-Only Music Statuses (public.music_statuses) ----------------

  suspend fun fetchMusicStatuses(): MusicStatusLoadResult =
    withContext(Dispatchers.IO) {
      try {
        val (code, body) = executeRest("GET", "music_statuses?select=*")
        if (code !in 200..299) {
          return@withContext MusicStatusLoadResult.Failure(
            classifyMusicStatusHttpError(code, body),
          )
        }
        val map = linkedMapOf<String, MusicStatus>()
        json.parseToJsonElement(body).jsonArray.forEach { el ->
          val row = el.jsonObject
          val uid = row["user_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
          val text = row["status_text"]?.jsonPrimitive?.contentOrNull ?: return@forEach
          val expiresAtMs =
            parseIsoEpochMs(row["expires_at"]?.jsonPrimitive?.contentOrNull) ?: return@forEach
          val updatedAtMs =
            parseIsoEpochMs(row["updated_at"]?.jsonPrimitive?.contentOrNull) ?: 0L
          map[uid] =
            MusicStatus(
              userId = uid,
              text = text,
              category = row["category"]?.jsonPrimitive?.contentOrNull,
              emoji = row["emoji"]?.jsonPrimitive?.contentOrNull,
              updatedAtMs = updatedAtMs,
              expiresAtMs = expiresAtMs,
            )
        }
        MusicStatusLoadResult.Success(map)
      } catch (t: Throwable) {
        MusicStatusLoadResult.Failure(classifyMusicStatusThrowable(t))
      }
    }

  /**
   * Observes Music Statuses using safe `callbackFlow` + `INSERT`/`UPDATE` Realtime refresh
   * + `friendships` refresh + 20s polling fallback (never subscribes to `DELETE`).
   */
  fun observeMusicStatuses(): Flow<MusicStatusLoadResult> =
    observeTableFlow("music_statuses", "friendships") { fetchMusicStatuses() }

  /**
   * Upserts the owner's single active Music Status.
   * Explicitly sends `"expires_at": null` and omits `created_at`/`updated_at` so the database
   * trigger assigns an authoritative `now() + 24 hours` expiry on both INSERT and UPDATE
   * (including replacing an already-expired status).
   */
  suspend fun setMusicStatus(
    rawText: String,
    category: String?,
    emoji: String?,
  ): Result<MusicStatus> =
    withContext(Dispatchers.IO) {
      val uid = currentUid
        ?: return@withContext Result.failure(IllegalStateException(MusicStatusError.Unauthorized.message))
      val normalizedText =
        validateAndNormalizeStatus(rawText).getOrElse { return@withContext Result.failure(it) }
      try {
        val body =
          buildJsonObject {
            put("user_id", uid)
            put("status_text", normalizedText)
            if (!category.isNullOrBlank()) put("category", category) else put("category", JsonNull)
            if (!emoji.isNullOrBlank()) put("emoji", emoji) else put("emoji", JsonNull)
            put("expires_at", JsonNull) // Trigger assigns authoritative now() + 24h
          }.toString()
        val (code, respBody) =
          executeRest(
            method = "POST",
            pathWithQuery = "music_statuses?on_conflict=user_id",
            bodyJson = body,
            prefer = "resolution=merge-duplicates,return=representation",
          )
        if (code !in 200..299) {
          val err = classifyMusicStatusHttpError(code, respBody)
          return@withContext Result.failure(IllegalStateException(err.message))
        }
        val row =
          runCatching { json.parseToJsonElement(respBody).jsonArray.firstOrNull()?.jsonObject }
            .getOrNull()
        val nowMs = System.currentTimeMillis()
        val saved =
          MusicStatus(
            userId = uid,
            text = row?.get("status_text")?.jsonPrimitive?.contentOrNull ?: normalizedText,
            category = row?.get("category")?.jsonPrimitive?.contentOrNull ?: category,
            emoji = row?.get("emoji")?.jsonPrimitive?.contentOrNull ?: emoji,
            updatedAtMs =
              parseIsoEpochMs(row?.get("updated_at")?.jsonPrimitive?.contentOrNull) ?: nowMs,
            expiresAtMs =
              parseIsoEpochMs(row?.get("expires_at")?.jsonPrimitive?.contentOrNull)
                ?: (nowMs + DEFAULT_MUSIC_STATUS_TTL_MS),
          )
        _realtimeRefresh.tryEmit("music_statuses")
        Result.success(saved)
      } catch (t: Throwable) {
        val err = classifyMusicStatusThrowable(t)
        Result.failure(IllegalStateException(err.message, t))
      }
    }

  suspend fun clearMusicStatus(): Result<Unit> =
    withContext(Dispatchers.IO) {
      val uid = currentUid
        ?: return@withContext Result.failure(IllegalStateException(MusicStatusError.Unauthorized.message))
      try {
        val (code, respBody) =
          executeRest("DELETE", "music_statuses?user_id=eq.${enc(uid)}")
        if (code !in 200..299) {
          val err = classifyMusicStatusHttpError(code, respBody)
          return@withContext Result.failure(IllegalStateException(err.message))
        }
        _realtimeRefresh.tryEmit("music_statuses")
        Result.success(Unit)
      } catch (t: Throwable) {
        val err = classifyMusicStatusThrowable(t)
        Result.failure(IllegalStateException(err.message, t))
      }
    }

  // ---------------- Direct Messages ----------------

  private suspend fun loadChats(uid: String): List<ChatSummary> {
    val (code, body) =
      executeRest(
        "GET",
        "direct_messages?or=(sender_id.eq.${enc(uid)},receiver_id.eq.${enc(uid)})&select=*&order=created_at.desc&limit=100",
      )
    if (code !in 200..299) return emptyList()
    val byChat = linkedMapOf<String, ChatSummary>()
    val unread = mutableMapOf<String, Int>()
    json.parseToJsonElement(body).jsonArray.forEach { el ->
      val row = el.jsonObject
      val senderId = row["sender_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
      val receiverId = row["receiver_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
      val cid = chatIdFor(senderId, receiverId)
      val content = row["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
      val readAt = row["read_at"]?.jsonPrimitive?.contentOrNull
      if (receiverId == uid && readAt.isNullOrBlank()) {
        unread[cid] = (unread[cid] ?: 0) + 1
      }
      if (!byChat.containsKey(cid)) {
        val parsed = decodeMessageContent(content)
        byChat[cid] =
          ChatSummary(
            chatId = cid,
            participants = listOf(senderId, receiverId).sorted(),
            lastMessage = parsed.preview,
            lastMessageTime = row["created_at"]?.jsonPrimitive?.contentOrNull?.toFirebaseTimestamp(),
            unreadCount = emptyMap(),
          )
      }
    }
    return byChat.values.map { summary ->
      val count = unread[summary.chatId] ?: 0
      summary.copy(unreadCount = mapOf(uid to count))
    }
  }

  fun observeChats(uid: String): Flow<List<ChatSummary>> =
    observeTableFlow("direct_messages") { loadChats(uid) }

  private suspend fun loadMessages(chatId: String): List<ChatMessage> {
    val parts = chatId.split("_")
    if (parts.size != 2) return emptyList()
    val (u1, u2) = parts
    val filter =
      "or=(and(sender_id.eq.${enc(u1)},receiver_id.eq.${enc(u2)}),and(sender_id.eq.${enc(u2)},receiver_id.eq.${enc(u1)}))"
    val (code, body) =
      executeRest("GET", "direct_messages?$filter&select=*&order=created_at.asc&limit=200")
    if (code !in 200..299) return emptyList()
    return json.parseToJsonElement(body).jsonArray.mapNotNull { el ->
      val row = el.jsonObject
      val msgId = row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
      val senderId = row["sender_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
      val content = row["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
      val parsed = decodeMessageContent(content)
      ChatMessage(
        messageId = msgId,
        senderId = senderId,
        type = parsed.type,
        text = parsed.text,
        roomCode = parsed.roomCode,
        roomHostName = parsed.roomHostName,
        trackData = parsed.trackData,
        timestamp = row["created_at"]?.jsonPrimitive?.contentOrNull?.toFirebaseTimestamp(),
      )
    }
  }

  fun observeMessages(chatId: String): Flow<List<ChatMessage>> =
    observeTableFlow("direct_messages") { loadMessages(chatId) }

  suspend fun markChatRead(chatId: String) =
    withContext(Dispatchers.IO) {
      val uid = currentUid ?: return@withContext
      val parts = chatId.split("_")
      if (parts.size != 2) return@withContext
      val otherUid = if (parts[0] == uid) parts[1] else parts[0]
      runCatching {
        val body = buildJsonObject { put("read_at", Instant.now().toString()) }.toString()
        executeRest(
          "PATCH",
          "direct_messages?sender_id=eq.${enc(otherUid)}&receiver_id=eq.${enc(uid)}&read_at=is.null",
          bodyJson = body,
        )
        _realtimeRefresh.tryEmit("direct_messages")
      }
    }

  suspend fun sendTextMessage(friendUid: String, text: String): Result<Unit> =
    sendDirectMessageContent(friendUid, text.trim())

  suspend fun sendRoomInvite(
    friendUid: String,
    roomCode: String,
    hostName: String,
  ): Result<Unit> {
    val payload =
      json.encodeToString(
        InvitePayload.serializer(),
        InvitePayload(roomCode = roomCode, hostName = hostName),
      )
    return sendDirectMessageContent(friendUid, "$PREFIX_ROOM_INVITE$payload")
  }

  suspend fun sendTrackShare(friendUid: String, track: SocialTrack): Result<Unit> {
    val payload =
      json.encodeToString(
        TrackSharePayload.serializer(),
        TrackSharePayload(
          title = track.title,
          artist = track.artist,
          thumbnailUrl = track.thumbnailUrl,
          videoId = track.videoId,
        ),
      )
    return sendDirectMessageContent(friendUid, "$PREFIX_TRACK_SHARE$payload")
  }

  suspend fun sendTrackNote(
    friendUid: String,
    track: SocialTrack,
    note: String?,
    positionMs: Long?,
  ): Result<Unit> {
    val content = encodeTrackNoteContent(track = track, note = note, positionMs = positionMs)
    return sendDirectMessageContent(friendUid, content)
  }

  private suspend fun sendDirectMessageContent(friendUid: String, content: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uid = currentUid ?: error("Not signed in")
        val body =
          buildJsonObject {
            put("sender_id", uid)
            put("receiver_id", friendUid)
            put("content", content)
          }.toString()
        val (code, respBody) =
          executeRest(
            method = "POST",
            pathWithQuery = "direct_messages",
            bodyJson = body,
            prefer = "return=minimal",
          )
        if (code !in 200..299) {
          error("Failed to send message ($code): $respBody")
        }
        _realtimeRefresh.tryEmit("direct_messages")
        Unit
      }
    }

  // ---------------- Realtime WebSocket (Phoenix Channels v1.0.0) ----------------

  private fun connectRealtime() {
    synchronized(realtimeLock) {
      if (realtimeSocket != null) return
      val wsUrl =
        "${baseUrl.replace("https://", "wss://").replace("http://", "ws://")}/realtime/v1/websocket?apikey=$anonKey&vsn=1.0.0"
      val request = Request.Builder().url(wsUrl).build()
      realtimeSocket =
        okHttp.newWebSocket(
          request,
          object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
              Log.d(TAG, "Realtime WebSocket connected")
              joinPostgresChannel(webSocket, "direct_messages")
              joinPostgresChannel(webSocket, "friendships")
              // Never subscribe to DELETE events on music_statuses (RLS does not filter DELETE).
              joinPostgresChannel(webSocket, "music_statuses", listOf("INSERT", "UPDATE"))
              joinPostgresChannel(webSocket, "friendship_together_hours", listOf("INSERT", "UPDATE"))
              startHeartbeat(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
              handleRealtimeFrame(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
              synchronized(realtimeLock) {
                if (realtimeSocket === webSocket) realtimeSocket = null
              }
              heartbeatJob?.cancel()
              scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
              Log.w(TAG, "Realtime WebSocket failure: ${t.message}")
              synchronized(realtimeLock) {
                if (realtimeSocket === webSocket) realtimeSocket = null
              }
              heartbeatJob?.cancel()
              scheduleReconnect()
            }
          },
        )
    }
  }

  private fun joinPostgresChannel(
    webSocket: WebSocket,
    table: String,
    events: List<String> = listOf("*"),
  ) {
    val ref = refCounter.getAndIncrement().toString()
    val token = accessToken ?: anonKey
    val changeFilters =
      events.map { evt ->
        buildJsonObject {
          put("event", evt)
          put("schema", "public")
          put("table", table)
        }
      }
    val envelope =
      buildJsonObject {
        put("topic", "realtime:public:$table")
        put("event", "phx_join")
        put("ref", ref)
        put(
          "payload",
          buildJsonObject {
            put("access_token", token)
            put(
              "config",
              buildJsonObject {
                put("postgres_changes", JsonArray(changeFilters))
              },
            )
          },
        )
      }.toString()
    webSocket.send(envelope)
  }

  private fun startHeartbeat(webSocket: WebSocket) {
    heartbeatJob?.cancel()
    heartbeatJob =
      scope.launch {
        while (realtimeSocket === webSocket) {
          delay(HEARTBEAT_INTERVAL_MS)
          val ref = refCounter.getAndIncrement().toString()
          val hb =
            buildJsonObject {
              put("topic", "phoenix")
              put("event", "heartbeat")
              put("payload", buildJsonObject {})
              put("ref", ref)
            }.toString()
          webSocket.send(hb)
        }
      }
  }

  private fun scheduleReconnect() {
    if (currentUid == null || reconnectJob?.isActive == true) return
    reconnectJob =
      scope.launch {
        delay(5_000L)
        if (currentUid != null) {
          connectRealtime()
        }
      }
  }

  private fun disconnectRealtime() {
    reconnectJob?.cancel()
    heartbeatJob?.cancel()
    realtimeSocket?.close(1000, "Signed out")
    realtimeSocket = null
  }

  private fun handleRealtimeFrame(text: String) {
    runCatching {
      val root = json.parseToJsonElement(text).jsonObject
      val event = root["event"]?.jsonPrimitive?.contentOrNull ?: return
      if (event != "postgres_changes") return
      val data = root["payload"]?.jsonObject?.get("data")?.jsonObject ?: return
      val table = data["table"]?.jsonPrimitive?.contentOrNull ?: return
      val changeType = data["type"]?.jsonPrimitive?.contentOrNull.orEmpty()

      _realtimeRefresh.tryEmit(table)

      if (table == "direct_messages" && changeType == "INSERT") {
        val record = data["record"]?.jsonObject ?: return
        val msgId = record["id"]?.jsonPrimitive?.contentOrNull ?: return
        val senderId = record["sender_id"]?.jsonPrimitive?.contentOrNull ?: return
        val receiverId = record["receiver_id"]?.jsonPrimitive?.contentOrNull ?: return
        val content = record["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (receiverId == currentUid) {
          val parsed = decodeMessageContent(content)
          scope.launch {
            val sender = profileCache[senderId] ?: getUser(senderId)
            _incomingMessages.emit(
              IncomingDirectMessage(
                messageId = msgId,
                senderId = senderId,
                receiverId = receiverId,
                senderName = sender?.displayName?.ifBlank { sender.handle } ?: "Friend",
                senderHandle = sender?.handle.orEmpty(),
                senderAvatarUrl = sender?.photoUrl,
                previewText = parsed.preview,
              ),
            )
          }
        }
      }
    }
  }

  private fun <T> observeTableFlow(
    vararg tables: String,
    loader: suspend () -> T,
  ): Flow<T> =
    callbackFlow {
      val targetSet = tables.toSet()
      runCatching { loader() }.onSuccess { trySend(it) }

      val pollJob =
        launch(Dispatchers.IO) {
          while (true) {
            delay(POLL_FALLBACK_MS)
            runCatching { loader() }.onSuccess { trySend(it) }
          }
        }
      val rtJob =
        launch(Dispatchers.IO) {
          _realtimeRefresh.collect { changedTable ->
            if (changedTable in targetSet) {
              runCatching { loader() }.onSuccess { trySend(it) }
            }
          }
        }
      awaitClose {
        pollJob.cancel()
        rtJob.cancel()
      }
    }.flowOn(Dispatchers.IO)

  // ---------------- Serialization & Parsing Helpers ----------------

  @Serializable
  private data class InvitePayload(
    @SerialName("room_code") val roomCode: String,
    @SerialName("host_name") val hostName: String,
  )

  @Serializable
  private data class TrackSharePayload(
    val title: String,
    val artist: String,
    @SerialName("thumbnail_url") val thumbnailUrl: String = "",
    @SerialName("video_id") val videoId: String = "",
  )

  private data class ParsedContent(
    val type: String,
    val text: String,
    val preview: String,
    val roomCode: String? = null,
    val roomHostName: String? = null,
    val trackData: SocialTrack? = null,
  )

  private fun decodeMessageContent(content: String): ParsedContent {
    return when {
      content.startsWith(PREFIX_ROOM_INVITE) -> {
        val raw = content.removePrefix(PREFIX_ROOM_INVITE)
        val inv = runCatching { json.decodeFromString(InvitePayload.serializer(), raw) }.getOrNull()
        if (inv != null) {
          ParsedContent(
            type = ChatMessage.TYPE_ROOM_INVITE,
            text = "Invited you to Listen Together room ${inv.roomCode}",
            preview = "Room Invite: ${inv.roomCode}",
            roomCode = inv.roomCode,
            roomHostName = inv.hostName,
          )
        } else {
          ParsedContent(ChatMessage.TYPE_TEXT, content, content)
        }
      }
      content.startsWith(PREFIX_TRACK_SHARE) -> {
        val raw = content.removePrefix(PREFIX_TRACK_SHARE)
        val tr = runCatching { json.decodeFromString(TrackSharePayload.serializer(), raw) }.getOrNull()
        if (tr != null) {
          ParsedContent(
            type = ChatMessage.TYPE_TRACK_SHARE,
            text = "${tr.title} — ${tr.artist}",
            preview = "Shared track: ${tr.title}",
            trackData =
              SocialTrack(
                title = tr.title,
                artist = tr.artist,
                thumbnailUrl = tr.thumbnailUrl,
                videoId = tr.videoId,
              ),
          )
        } else {
          ParsedContent(ChatMessage.TYPE_TEXT, content, content)
        }
      }
      else -> ParsedContent(ChatMessage.TYPE_TEXT, content, content)
    }
  }

  private fun JsonObject.toSocialUser(): SocialUser {
    val uid = this["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val lastSeenMs =
      this["last_seen"]?.jsonPrimitive?.contentOrNull?.let {
        runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L)
      } ?: 0L
    val isPlaying = this["is_playing"]?.jsonPrimitive?.booleanOrNull ?: false
    val title = this["song_title"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val artist = this["artist"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val thumb = this["thumbnail_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val videoId = this["video_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val track =
      if (videoId.isNotBlank() || title.isNotBlank()) {
        SocialTrack(
          title = title,
          artist = artist,
          thumbnailUrl = thumb,
          videoId = videoId,
          updatedAt = lastSeenMs,
        )
      } else {
        null
      }
    val isOnlineRecent =
      lastSeenMs > 0L && (System.currentTimeMillis() - lastSeenMs) <= FriendEntry.PRESENCE_TIMEOUT_MS
    return SocialUser(
      uid = uid,
      handle = this["username"]?.jsonPrimitive?.contentOrNull.orEmpty(),
      displayName = this["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
      photoUrl = this["avatar_url"]?.jsonPrimitive?.contentOrNull,
      friendCode =
        this["friend_code"]?.jsonPrimitive?.contentOrNull?.ifBlank { generateFriendCode(uid) }
          ?: generateFriendCode(uid),
      isOnline = isOnlineRecent,
      isPlaying = isPlaying,
      songTitle = title,
      artist = artist,
      thumbnailUrl = thumb,
      roomCode = this["room_code"]?.jsonPrimitive?.contentOrNull,
      updatedAt = lastSeenMs,
      currentTrack = track,
    )
  }

  private fun String.toFirebaseTimestamp(): Timestamp? =
    runCatching { Timestamp(Date.from(Instant.parse(this))) }.getOrNull()
}

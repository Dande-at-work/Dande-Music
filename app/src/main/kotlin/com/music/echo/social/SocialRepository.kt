package echo.music.iad1tya.social

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

@Singleton
class SocialRepository
@Inject
constructor(
  private val auth: FirebaseAuth,
  private val firestore: FirebaseFirestore,
) {
  val currentUid: String?
    get() = auth.currentUser?.uid

  private fun usersCol() = firestore.collection("users")

  private fun requestsCol() = firestore.collection("friendRequests")

  private fun friendListCol(uid: String) =
    firestore.collection("friends").document(uid).collection("list")

  private fun chatsCol() = firestore.collection("chats")

  private fun messagesCol(chatId: String) =
    chatsCol().document(chatId).collection("messages")

  // ---------------- Auth & Profile ----------------

  suspend fun signInAnonymously(): Result<String> = runCatching {
    val existing = auth.currentUser
    if (existing != null) return@runCatching existing.uid
    auth.signInAnonymously().await().user?.uid
      ?: error("Anonymous sign-in returned null user")
  }

  suspend fun signInWithGoogleIdToken(idToken: String): Result<String> = runCatching {
    val credential = GoogleAuthProvider.getCredential(idToken, null)
    auth.signInWithCredential(credential).await().user?.uid
      ?: error("Google sign-in returned null user")
  }

  fun signOut() {
    auth.signOut()
  }

  suspend fun getUser(uid: String): SocialUser? {
    val snap = usersCol().document(uid).get().await()
    if (!snap.exists()) return null
    return snap.toSocialUser()
  }

  fun observeUser(uid: String): Flow<SocialUser?> = callbackFlow {
    val reg =
      usersCol().document(uid).addSnapshotListener { snap, err ->
        if (err != null) {
          trySend(null)
          return@addSnapshotListener
        }
        trySend(if (snap != null && snap.exists()) snap.toSocialUser() else null)
      }
    awaitClose { reg.remove() }
  }

  suspend fun isHandleAvailable(rawHandle: String, excludeUid: String? = null): Boolean {
    val handle = normalizeHandle(rawHandle)
    if (handle.length < 3) return false
    val query = usersCol().whereEqualTo("handle", handle).limit(2).get().await()
    return query.documents.none { it.id != excludeUid }
  }

  suspend fun createOrCompleteProfile(
    rawHandle: String,
    displayName: String,
    photoUrl: String? = null,
  ): Result<SocialUser> = runCatching {
    val uid = currentUid ?: error("Not signed in")
    val handle = normalizeHandle(rawHandle)
    require(handle.length >= 3) { "Handle must be at least 3 characters" }
    require(displayName.isNotBlank()) { "Display name cannot be empty" }
    if (!isHandleAvailable(handle, excludeUid = uid)) {
      error("@$handle is already taken")
    }
    val code = generateFriendCode(uid)
    val user =
      SocialUser(
        uid = uid,
        handle = handle,
        displayName = displayName.trim(),
        photoUrl = photoUrl ?: auth.currentUser?.photoUrl?.toString(),
        friendCode = code,
        isOnline = true,
      )
    val data =
      hashMapOf<String, Any?>(
        "uid" to user.uid,
        "handle" to user.handle,
        "displayName" to user.displayName,
        "photoUrl" to user.photoUrl,
        "friendCode" to user.friendCode,
        "isOnline" to true,
      )
    usersCol().document(uid).set(data, SetOptions.merge()).await()
    user
  }

  /**
   * Atomically updates `users/{uid}` and every symmetric `friends/{friendUid}/list/{uid}` entry
   * using a Firestore batch write so friends immediately see the new displayName and @handle.
   */
  suspend fun updateProfile(rawHandle: String, displayName: String): Result<SocialUser> =
    runCatching {
      val uid = currentUid ?: error("Not signed in")
      val handle = normalizeHandle(rawHandle)
      val cleanName = displayName.trim()
      require(handle.length >= 3) { "Handle must be at least 3 characters" }
      require(cleanName.isNotBlank()) { "Display name cannot be empty" }
      if (!isHandleAvailable(handle, excludeUid = uid)) {
        error("@$handle is already taken")
      }

      val myFriendsSnap = friendListCol(uid).get().await()
      val batch = firestore.batch()
      batch.set(
        usersCol().document(uid),
        mapOf("handle" to handle, "displayName" to cleanName, "friendCode" to generateFriendCode(uid)),
        SetOptions.merge(),
      )
      for (doc in myFriendsSnap.documents) {
        val friendUid = doc.id
        batch.set(
          friendListCol(friendUid).document(uid),
          mapOf("handle" to handle, "displayName" to cleanName),
          SetOptions.merge(),
        )
      }
      batch.commit().await()

      getUser(uid) ?: SocialUser(uid = uid, handle = handle, displayName = cleanName, isOnline = true)
    }

  suspend fun setOnlineStatus(isOnline: Boolean) {
    val uid = currentUid ?: return
    runCatching {
      val payload =
        hashMapOf<String, Any?>(
          "isOnline" to isOnline,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      if (!isOnline) {
        payload["isPlaying"] = false
      }
      usersCol().document(uid).set(payload, SetOptions.merge()).await()
    }
  }

  suspend fun heartbeatPresence() {
    val uid = currentUid ?: return
    runCatching {
      usersCol()
        .document(uid)
        .set(
          mapOf("isOnline" to true, "updatedAt" to FieldValue.serverTimestamp()),
          SetOptions.merge(),
        )
        .await()
    }
  }

  suspend fun markOffline() {
    val uid = currentUid ?: return
    runCatching {
      usersCol()
        .document(uid)
        .set(
          mapOf(
            "isOnline" to false,
            "isPlaying" to false,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
          SetOptions.merge(),
        )
        .await()
    }
  }

  suspend fun updateCurrentTrack(track: SocialTrack?) {
    val uid = currentUid ?: return
    runCatching {
      val payload =
        mapOf(
          "currentTrack" to track?.toMap(),
          "isOnline" to true,
        )
      usersCol().document(uid).set(payload, SetOptions.merge()).await()
    }
  }

  suspend fun updatePresence(
    isPlaying: Boolean,
    songTitle: String,
    artist: String,
    thumbnailUrl: String,
    videoId: String?,
    roomCode: String?,
  ) {
    val uid = currentUid ?: return
    val track =
      if (!videoId.isNullOrBlank() || songTitle.isNotBlank()) {
        SocialTrack(
          title = songTitle,
          artist = artist,
          thumbnailUrl = thumbnailUrl,
          videoId = videoId.orEmpty(),
          updatedAt = System.currentTimeMillis(),
        )
      } else {
        null
      }
    runCatching {
      val payload =
        hashMapOf<String, Any?>(
          "isOnline" to true,
          "isPlaying" to isPlaying,
          "songTitle" to songTitle,
          "artist" to artist,
          "thumbnailUrl" to thumbnailUrl,
          "roomCode" to roomCode?.takeIf { it.isNotBlank() },
          "currentTrack" to track?.toMap(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      usersCol().document(uid).set(payload, SetOptions.merge()).await()
    }
  }

  // ---------------- Search & Friend Requests ----------------

  suspend fun searchUsersByHandle(rawQuery: String): List<SocialUser> {
    val trimmed = rawQuery.trim()
    val prefix = normalizeHandle(trimmed)
    val upperCode = trimmed.uppercase()
    if (prefix.isEmpty() && upperCode.isEmpty()) return emptyList()
    val myUid = currentUid
    val results = linkedMapOf<String, SocialUser>()
    if (prefix.isNotEmpty()) {
      val snap =
        usersCol()
          .orderBy("handle")
          .startAt(prefix)
          .endAt(prefix + "\uf8ff")
          .limit(20)
          .get()
          .await()
      snap.documents.mapNotNull { it.toSocialUser() }.filter { it.uid != myUid }.forEach {
        results[it.uid] = it
      }
    }
    if (upperCode.length == 6 && upperCode.all { it.isLetterOrDigit() }) {
      val codeSnap = usersCol().whereEqualTo("friendCode", upperCode).limit(5).get().await()
      codeSnap.documents.mapNotNull { it.toSocialUser() }.filter { it.uid != myUid }.forEach {
        results[it.uid] = it
      }
    }
    return results.values.toList()
  }

  suspend fun sendFriendRequest(toUser: SocialUser): Result<Unit> = runCatching {
    val uid = currentUid ?: error("Not signed in")
    val me = getUser(uid) ?: error("Complete your profile first")
    require(toUser.uid != uid) { "You cannot add yourself" }

    // Prevent duplicate pending requests
    val existing =
      requestsCol()
        .whereEqualTo("fromUid", uid)
        .whereEqualTo("toUid", toUser.uid)
        .whereEqualTo("status", FriendRequest.STATUS_PENDING)
        .get()
        .await()
    if (!existing.isEmpty) return@runCatching

    val doc = requestsCol().document()
    val payload =
      mapOf(
        "fromUid" to me.uid,
        "fromHandle" to me.handle,
        "fromName" to me.displayName,
        "toUid" to toUser.uid,
        "status" to FriendRequest.STATUS_PENDING,
        "createdAt" to Timestamp.now(),
      )
    doc.set(payload).await()
  }

  fun observeIncomingRequests(uid: String): Flow<List<FriendRequest>> = callbackFlow {
    val reg =
      requestsCol()
        .whereEqualTo("toUid", uid)
        .whereEqualTo("status", FriendRequest.STATUS_PENDING)
        .addSnapshotListener { snap, err ->
          if (err != null) {
            trySend(emptyList())
            return@addSnapshotListener
          }
          val list =
            snap?.documents?.mapNotNull { doc ->
              FriendRequest(
                requestId = doc.id,
                fromUid = doc.getString("fromUid") ?: return@mapNotNull null,
                fromHandle = doc.getString("fromHandle") ?: "",
                fromName = doc.getString("fromName") ?: "",
                toUid = doc.getString("toUid") ?: uid,
                status = doc.getString("status") ?: FriendRequest.STATUS_PENDING,
                createdAt = doc.getTimestamp("createdAt"),
              )
            } ?: emptyList()
          trySend(list.sortedByDescending { it.createdAt?.seconds ?: 0L })
        }
    awaitClose { reg.remove() }
  }

  /** Accepts a friend request and symmetrically adds both users to `friends/{uid}/list/{otherUid}`. */
  suspend fun acceptFriendRequest(request: FriendRequest): Result<Unit> = runCatching {
    val myUid = currentUid ?: error("Not signed in")
    val me = getUser(myUid) ?: error("Profile not loaded")
    val now = Timestamp.now()

    val batch = firestore.batch()
    batch.update(requestsCol().document(request.requestId), "status", FriendRequest.STATUS_ACCEPTED)
    batch.set(
      friendListCol(myUid).document(request.fromUid),
      mapOf(
        "friendUid" to request.fromUid,
        "handle" to request.fromHandle,
        "displayName" to request.fromName,
        "addedAt" to now,
      ),
    )
    batch.set(
      friendListCol(request.fromUid).document(myUid),
      mapOf(
        "friendUid" to myUid,
        "handle" to me.handle,
        "displayName" to me.displayName,
        "addedAt" to now,
      ),
    )
    batch.commit().await()
  }

  suspend fun declineFriendRequest(requestId: String): Result<Unit> = runCatching {
    requestsCol().document(requestId).update("status", FriendRequest.STATUS_REJECTED).await()
  }

  // ---------------- Friends List (with live presence & currentTrack) ----------------

  fun observeFriends(uid: String): Flow<List<FriendEntry>> = callbackFlow {
    val userListeners = mutableMapOf<String, com.google.firebase.firestore.ListenerRegistration>()
    val entries = linkedMapOf<String, FriendEntry>()

    fun emit() {
      trySend(
        entries.values.sortedWith(
          compareByDescending<FriendEntry> { it.isActivelyListening }
            .thenByDescending { !it.roomCode.isNullOrBlank() }
            .thenByDescending { it.isOnline },
        ),
      )
    }

    val listReg =
      friendListCol(uid).addSnapshotListener { snap, err ->
        if (err != null || snap == null) {
          trySend(emptyList())
          return@addSnapshotListener
        }
        val activeIds = snap.documents.map { it.id }.toSet()

        // Remove listeners for unfriended users
        val removed = userListeners.keys - activeIds
        removed.forEach { oldId ->
          userListeners.remove(oldId)?.remove()
          entries.remove(oldId)
        }

        for (doc in snap.documents) {
          val fUid = doc.id
          val base =
            entries[fUid]
              ?: FriendEntry(
                friendUid = fUid,
                handle = doc.getString("handle") ?: "",
                displayName = doc.getString("displayName") ?: "",
                addedAt = doc.getTimestamp("addedAt"),
              )
          entries[fUid] =
            base.copy(
              handle = doc.getString("handle") ?: base.handle,
              displayName = doc.getString("displayName") ?: base.displayName,
              addedAt = doc.getTimestamp("addedAt") ?: base.addedAt,
            )

          if (!userListeners.containsKey(fUid)) {
            userListeners[fUid] =
              usersCol().document(fUid).addSnapshotListener { uSnap, _ ->
                if (uSnap != null && uSnap.exists()) {
                  val u = uSnap.toSocialUser()
                  val cur = entries[fUid] ?: return@addSnapshotListener
                  entries[fUid] =
                    cur.copy(
                      handle = u.handle.ifBlank { cur.handle },
                      displayName = u.displayName.ifBlank { cur.displayName },
                      friendCode = u.friendCode,
                      isOnline = u.isOnline,
                      isPlaying = u.isPlaying,
                      songTitle = u.songTitle,
                      artist = u.artist,
                      thumbnailUrl = u.thumbnailUrl,
                      roomCode = u.roomCode,
                      updatedAt = u.updatedAt,
                      currentTrack = u.currentTrack,
                    )
                  emit()
                }
              }
          }
        }
        emit()
      }

    awaitClose {
      listReg.remove()
      userListeners.values.forEach { it.remove() }
      userListeners.clear()
    }
  }

  // ---------------- 1-on-1 Direct Messaging & Room Invites ----------------

  fun observeChats(uid: String): Flow<List<ChatSummary>> = callbackFlow {
    val reg =
      chatsCol()
        .whereArrayContains("participants", uid)
        .addSnapshotListener { snap, err ->
          if (err != null || snap == null) {
            trySend(emptyList())
            return@addSnapshotListener
          }
          val chats =
            snap.documents.map { doc ->
              val unreadRaw = doc.get("unreadCount") as? Map<*, *>
              val unreadMap =
                unreadRaw?.entries?.associate { (k, v) ->
                  k.toString() to ((v as? Number)?.toInt() ?: 0)
                } ?: emptyMap()
              ChatSummary(
                chatId = doc.id,
                participants =
                  (doc.get("participants") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                lastMessage = doc.getString("lastMessage") ?: "",
                lastMessageTime = doc.getTimestamp("lastMessageTime"),
                unreadCount = unreadMap,
              )
            }
          trySend(chats.sortedByDescending { it.lastMessageTime?.seconds ?: 0L })
        }
    awaitClose { reg.remove() }
  }

  fun observeMessages(chatId: String): Flow<List<ChatMessage>> = callbackFlow {
    val reg =
      messagesCol(chatId)
        .orderBy("timestamp", Query.Direction.ASCENDING)
        .addSnapshotListener { snap, err ->
          if (err != null || snap == null) {
            trySend(emptyList())
            return@addSnapshotListener
          }
          val list =
            snap.documents.map { doc ->
              ChatMessage(
                messageId = doc.id,
                senderId = doc.getString("senderId") ?: "",
                type = doc.getString("type") ?: ChatMessage.TYPE_TEXT,
                text = doc.getString("text") ?: "",
                roomCode = doc.getString("roomCode"),
                roomHostName = doc.getString("roomHostName"),
                trackData = SocialTrack.fromMap(doc.get("trackData") as? Map<*, *>),
                timestamp = doc.getTimestamp("timestamp"),
              )
            }
          trySend(list)
        }
    awaitClose { reg.remove() }
  }

  suspend fun markChatRead(chatId: String) {
    val uid = currentUid ?: return
    runCatching {
      chatsCol()
        .document(chatId)
        .set(mapOf("unreadCount" to mapOf(uid to 0)), SetOptions.merge())
        .await()
    }
  }

  suspend fun sendTextMessage(friendUid: String, text: String): Result<Unit> =
    sendChatPayload(
      friendUid = friendUid,
      type = ChatMessage.TYPE_TEXT,
      text = text.trim(),
      preview = text.trim(),
    )

  suspend fun sendRoomInvite(
    friendUid: String,
    roomCode: String,
    hostName: String,
  ): Result<Unit> =
    sendChatPayload(
      friendUid = friendUid,
      type = ChatMessage.TYPE_ROOM_INVITE,
      text = "Invited you to Listen Together room $roomCode",
      preview = "🎧 Room Invite: $roomCode",
      roomCode = roomCode,
      roomHostName = hostName,
    )

  suspend fun sendTrackShare(friendUid: String, track: SocialTrack): Result<Unit> =
    sendChatPayload(
      friendUid = friendUid,
      type = ChatMessage.TYPE_TRACK_SHARE,
      text = "${track.title} — ${track.artist}",
      preview = "🎵 ${track.title}",
      trackData = track,
    )

  private suspend fun sendChatPayload(
    friendUid: String,
    type: String,
    text: String,
    preview: String,
    roomCode: String? = null,
    roomHostName: String? = null,
    trackData: SocialTrack? = null,
  ): Result<Unit> = runCatching {
    val uid = currentUid ?: error("Not signed in")
    val chatId = chatIdFor(uid, friendUid)
    val now = Timestamp.now()
    val msgRef = messagesCol(chatId).document()
    val chatRef = chatsCol().document(chatId)

    val msgData =
      hashMapOf<String, Any?>(
        "senderId" to uid,
        "type" to type,
        "text" to text,
        "roomCode" to roomCode,
        "roomHostName" to roomHostName,
        "trackData" to trackData?.toMap(),
        "timestamp" to now,
      )

    val batch = firestore.batch()
    batch.set(msgRef, msgData)
    batch.set(
      chatRef,
      mapOf(
        "participants" to listOf(uid, friendUid).sorted(),
        "lastMessage" to preview,
        "lastMessageTime" to now,
        "unreadCount" to mapOf(friendUid to FieldValue.increment(1)),
      ),
      SetOptions.merge(),
    )
    batch.commit().await()
  }

  private fun com.google.firebase.firestore.DocumentSnapshot.toSocialUser(): SocialUser {
    val track = SocialTrack.fromMap(get("currentTrack") as? Map<*, *>)
    val updatedTs = getTimestamp("updatedAt")?.toDate()?.time ?: (getLong("updatedAt") ?: track?.updatedAt ?: 0L)
    return SocialUser(
      uid = getString("uid") ?: id,
      handle = getString("handle") ?: "",
      displayName = getString("displayName") ?: "",
      photoUrl = getString("photoUrl"),
      friendCode = getString("friendCode") ?: generateFriendCode(id),
      isOnline = getBoolean("isOnline") ?: false,
      isPlaying = getBoolean("isPlaying") ?: false,
      songTitle = getString("songTitle") ?: track?.title.orEmpty(),
      artist = getString("artist") ?: track?.artist.orEmpty(),
      thumbnailUrl = getString("thumbnailUrl") ?: track?.thumbnailUrl.orEmpty(),
      roomCode = getString("roomCode"),
      updatedAt = updatedTs,
      currentTrack = track,
      fcmToken = getString("fcmToken"),
    )
  }
}

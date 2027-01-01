package echo.music.iad1tya.listentogether

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.music.innertube.YouTube
import com.music.innertube.models.WatchEndpoint
import dagger.hilt.android.qualifiers.ApplicationContext
import echo.music.iad1tya.constants.ListenTogetherSmartResyncKey
import echo.music.iad1tya.constants.ListenTogetherSyncVolumeKey
import echo.music.iad1tya.extensions.currentMetadata
import echo.music.iad1tya.extensions.metadata
import echo.music.iad1tya.extensions.toMediaItem
import echo.music.iad1tya.models.MediaMetadata
import echo.music.iad1tya.models.MediaMetadata.Album
import echo.music.iad1tya.models.MediaMetadata.Artist
import echo.music.iad1tya.models.toMediaMetadata
import echo.music.iad1tya.playback.PlayerConnection
import echo.music.iad1tya.playback.queues.YouTubeQueue
import echo.music.iad1tya.utils.dataStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

@Singleton
class ListenTogetherManager
@Inject
constructor(
  private val client: ListenTogetherClient,
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val TAG = "ListenTogetherManager"

    private const val SYNC_DEBOUNCE_THRESHOLD_MS = 1000L

    private const val POSITION_TOLERANCE_MS = 2000L

    private const val PLAYBACK_POSITION_TOLERANCE_MS = 3000L
  }

  private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

  init {
    initialize()
    observePreferences()
  }

  private var playerConnection: PlayerConnection? = null
  private var eventCollectorJob: Job? = null
  private var queueObserverJob: Job? = null
  private var volumeObserverJob: Job? = null
  private var playerListenerRegistered = false

  private val syncHostVolumeEnabled = MutableStateFlow(true)
  private val smartResyncEnabled = MutableStateFlow(true)
  private var lastSyncedVolume: Float? = null
  private var previousMuteState: Boolean? = null
  private var muteForcedByPreference = false

  private var lastRole: RoomRole = RoomRole.NONE

  @Volatile private var isSyncing = false

  private var lastSyncedIsPlaying: Boolean? = null
  private var lastSyncedTrackId: String? = null

  private var lastSyncActionTime: Long = 0L

  private var bufferingTrackId: String? = null

  private var activeSyncJob: Job? = null

  private var currentTrackGeneration: Int = 0

  private var pendingSyncState: SyncStatePayload? = null

  private var bufferCompleteReceivedForTrack: String? = null

  val connectionState = client.connectionState
  val roomState = client.roomState
  val role = client.role
  val userId = client.userId
  val pendingJoinRequests = client.pendingJoinRequests
  val bufferingUsers = client.bufferingUsers
  val logs = client.logs
  val events = client.events
  val blockedUsernames = client.blockedUsernames
  val pendingSuggestions = client.pendingSuggestions
  val rtt = client.rtt

  private val togetherAccumulator =
    TogetherSessionAccumulator(
      store = SharedPreferencesTogetherHoursStore(context),
    ).also { acc ->
      acc.onSegmentCommitted = { checkpointId, deltaMs, _ ->
        val roomCode = roomState.value?.roomCode?.trim()?.uppercase().orEmpty()
        if (roomCode.isNotEmpty() && deltaMs > 0L) {
          val friends = boundFriendsByRoom[roomCode]?.toSet().orEmpty()
          val endedAtMs = System.currentTimeMillis()
          for (friendUid in friends) {
            val segId =
              java.util.UUID.nameUUIDFromBytes("$checkpointId:$friendUid".toByteArray()).toString()
            onFriendshipSegmentCommitted?.invoke(segId, friendUid, roomCode, endedAtMs, deltaMs)
          }
        }
      }
    }
  private val boundFriendsByRoom =
    java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
  @Volatile private var activeRoomCodeForMembership: String? = null
  @Volatile
  var onFriendshipSegmentCommitted:
    ((segmentId: String, friendUid: String, roomCode: String, endedAtEpochMs: Long, durationMs: Long) -> Unit)? =
    null
  @Volatile var onRoomJoined: ((roomCode: String) -> Unit)? = null
  @Volatile var onRoomMembersUpdated: ((roomCode: String) -> Unit)? = null
  @Volatile var onRoomLeft: ((roomCode: String) -> Unit)? = null
  private val _togetherHours = MutableStateFlow(togetherAccumulator.currentSnapshot())
  val togetherHours: StateFlow<TogetherHoursSnapshot> = _togetherHours.asStateFlow()
  private var togetherCheckpointJob: Job? = null
  private val hostCommandDedup = HostCommandDeduplicator()

  fun bindFriendToRoom(roomCode: String, friendUid: String) {
    val cleanRoom = roomCode.trim().uppercase()
    val cleanFriend = friendUid.trim()
    if (cleanRoom.isEmpty() || cleanFriend.isEmpty()) return
    boundFriendsByRoom
      .getOrPut(cleanRoom) { java.util.Collections.synchronizedSet(linkedSetOf()) }
      .add(cleanFriend)
  }

  val isInRoom: Boolean
    get() = client.isInRoom

  val isHost: Boolean
    get() = client.isHost

  val hasPersistedSession: Boolean
    get() = client.hasPersistedSession

  val allowParticipantControl: Boolean
    get() = roomState.value?.allowParticipantControl == true

  val canControlMusic: Boolean
    get() = !isInRoom || isHost || allowParticipantControl

  val isGuestPlaybackRestricted: Boolean
    get() = isInRoom && !canControlMusic

  val guestPlaybackRestricted =
    combine(client.roomState, client.role) { state, role ->
        role == RoomRole.GUEST && state?.allowParticipantControl != true
      }
      .stateIn(scope, SharingStarted.WhileSubscribed(5000), false)

  private val _chatMessages = MutableStateFlow<List<ChatMessagePayload>>(emptyList())
  val chatMessages: StateFlow<List<ChatMessagePayload>> = _chatMessages.asStateFlow()
  private val _unreadChatCount = MutableStateFlow(0)
  val unreadChatCount: StateFlow<Int> = _unreadChatCount.asStateFlow()
  private val _incomingRoomChat =
    kotlinx.coroutines.flow.MutableSharedFlow<ChatMessagePayload>(
      extraBufferCapacity = 32,
      onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
  val incomingRoomChatMessages: kotlinx.coroutines.flow.SharedFlow<ChatMessagePayload> =
    _incomingRoomChat
  private var chatListenerReg: ListenerRegistration? = null
  private var activeChatRoomCode: String? = null
  @Volatile private var isChatOpen = false
  private val seenMessageKeys = mutableSetOf<String>()
  private var firestoreChatMessages: List<ChatMessagePayload> = emptyList()
  private val wsChatMessages = mutableListOf<ChatMessagePayload>()
  private val pendingLocalChatMessages = mutableListOf<ChatMessagePayload>()
  private var lastSentSeekPos: Long = -1L
  private var lastSentSeekTime: Long = 0L
  private var authSignInInProgress = false

  private val playerListener =
    object : Player.Listener {
      override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        try {
          if (isSyncing || !isHost || !isInRoom) return

          val connection = playerConnection ?: return
          val player = connection.player

          Timber.tag(TAG).d("Play state changed: $playWhenReady (reason: $reason)")

          val currentTrackId = player.currentMediaItem?.mediaId
          if (currentTrackId != null && currentTrackId != lastSyncedTrackId) {
            Timber.tag(TAG)
              .d("[SYNC] Sending track change before play state: track = $currentTrackId")
            player.currentMetadata?.let { metadata ->
              sendTrackChangeInternal(metadata)
              lastSyncedTrackId = currentTrackId

              lastSyncedIsPlaying = false
            }

            if (playWhenReady) {
              Timber.tag(TAG).d("[SYNC] Host is playing, sending PLAY after track change")
              lastSyncedIsPlaying = true
              val position = player.currentPosition
              sendPlaybackActionWithSync {
                client.sendPlaybackAction(PlaybackActions.PLAY, position = position)
              }
            }
            return
          }

          sendPlayState(playWhenReady, player)
          syncTogetherHours()
          refreshIdleGuard()
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error in onPlayWhenReadyChanged")
        }
      }

      override fun onIsPlayingChanged(isPlaying: Boolean) {
        refreshIdleGuard()
      }

      private fun sendPlayState(playWhenReady: Boolean, player: Player) {
        try {
          val position = player.currentPosition

          if (playWhenReady) {
            Timber.tag(TAG).d("Sending PLAY at position $position")
            sendPlaybackActionWithSync {
              client.sendPlaybackAction(PlaybackActions.PLAY, position = position)
            }
            lastSyncedIsPlaying = true
          } else if (!playWhenReady && (lastSyncedIsPlaying == true)) {
            Timber.tag(TAG).d("Host sending PAUSE at position $position")
            sendPlaybackActionWithSync {
              client.sendPlaybackAction(PlaybackActions.PAUSE, position = position)
            }
            lastSyncedIsPlaying = false
          }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error in sendPlayState")
        }
      }

      override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        try {
          if (isSyncing || !isHost || !isInRoom) return
          if (mediaItem == null) return

          val connection = playerConnection ?: return
          val player = connection.player

          val trackId = mediaItem.mediaId
          if (trackId == lastSyncedTrackId) return

          lastSyncedTrackId = trackId
          val isPlaying = player.playWhenReady
          lastSyncedIsPlaying = isPlaying

          val metadata = player.currentMetadata ?: mediaItem.metadata
          if (metadata != null) {
            Timber.tag(TAG).d("Host sending track change: ${metadata.title} (isPlaying=$isPlaying)")
            sendTrackChangeInternal(metadata)

            if (isPlaying) {
              Timber.tag(TAG).d("Host is playing during track change, sending PLAY at pos=0")
              sendPlaybackActionWithSync {
                hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, metadata.id, 0L)
                client.sendPlaybackAction(
                  PlaybackActions.PLAY,
                  position = 0L,
                  serverTime = System.currentTimeMillis(),
                )
              }
            }
          }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error in onMediaItemTransition")
        }
      }

      override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
      ) {
        try {
          if (isSyncing || !isHost || !isInRoom) return

          if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
              // Item changed via seek/skip — onMediaItemTransition handles CHANGE_TRACK
              return
            }
            broadcastSeek(newPosition.positionMs)
          }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error in onPositionDiscontinuity")
        }
      }
    }

  fun setPlayerConnection(connection: PlayerConnection?) {
    Timber.tag(TAG).d("setPlayerConnection: ${connection != null}, isInRoom: $isInRoom")

    try {

      val oldConnection = playerConnection
      if (playerListenerRegistered && oldConnection != null) {
        try {
          oldConnection.player.removeListener(playerListener)
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error removing old player listener")
        }
        playerListenerRegistered = false
      }
      oldConnection?.shouldBlockPlaybackChanges = null
      oldConnection?.onSkipPrevious = null
      oldConnection?.onSkipNext = null
      oldConnection?.onRestartSong = null
      oldConnection?.onSeek = null
      oldConnection?.onGuestPlaybackCommand = null
      oldConnection?.onGuestPlayQueue = null

      playerConnection = connection
      refreshSyncCapabilities()
    } catch (e: Exception) {
      Timber.tag(TAG).e(e, "Error in setPlayerConnection")
    }
  }

  private fun broadcastSeek(positionMs: Long) {
    if (!isHost || !isInRoom) return
    val now = System.currentTimeMillis()
    if (kotlin.math.abs(positionMs - lastSentSeekPos) < 250L && (now - lastSentSeekTime) < 350L) {
      return
    }
    lastSentSeekPos = positionMs
    lastSentSeekTime = now
    Timber.tag(TAG).d("Host broadcasting SEEK to $positionMs")
    hostCommandDedup.recordHostBroadcast(PlaybackActions.SEEK, lastSyncedTrackId, positionMs)
    client.sendPlaybackAction(PlaybackActions.SEEK, position = positionMs, serverTime = now)
  }

  private fun sendPlaybackActionWithSync(action: () -> Unit) {
    if (!isHost) return
    isSyncing = true
    action()
    scope.launch {
      delay(300)
      isSyncing = false
    }
  }

  private fun refreshSyncCapabilities() {
    val connection = playerConnection ?: return

    connection.shouldBlockPlaybackChanges = { isGuestPlaybackRestricted }

    connection.onGuestPlaybackCommand =
      if (isInRoom && !isHost && allowParticipantControl) {
        { action, position ->
          val now = System.currentTimeMillis()
          android.util.Log.d(
            "ListenTogetherSync",
            "Guest sending command: action=$action, pos=$position",
          )
          client.sendHiddenGuestControl(
            PlaybackActionPayload(
              action = action,
              position = position,
              serverTime = if (action == PlaybackActions.PLAY || action == PlaybackActions.SEEK) now else null,
            ),
          )
          true
        }
      } else {
        null
      }

    connection.onGuestPlayQueue =
      if (isInRoom && !isHost && allowParticipantControl) {
        { queue ->
          val meta =
            queue.preloadItem
              ?: (queue as? echo.music.iad1tya.playback.queues.ListQueue)
                ?.let { lq -> lq.items.getOrNull(lq.startIndex)?.metadata }
          if (meta != null) {
            val trackInfo =
              TrackInfo(
                id = meta.id,
                title = meta.title,
                artist = meta.artists.joinToString(", ") { it.name },
                album = meta.album?.title,
                duration = if (meta.duration > 0) meta.duration.toLong() * 1000 else 180000L,
                thumbnail = meta.thumbnailUrl,
                suggestedBy = meta.suggestedBy,
              )
            android.util.Log.d(
              "ListenTogetherSync",
              "Guest sending CHANGE_TRACK: id=${trackInfo.id}, title=${trackInfo.title}",
            )
            client.sendHiddenGuestControl(
              PlaybackActionPayload(
                action = PlaybackActions.CHANGE_TRACK,
                trackId = trackInfo.id,
                position = 0L,
                trackInfo = trackInfo,
                serverTime = System.currentTimeMillis(),
              ),
            )
            true
          } else {
            // Always intercept so guest never mutates local ExoPlayer queue and diverges.
            scope.launch(Dispatchers.IO) {
              val status = runCatching { queue.getInitialStatus() }.getOrNull()
              val resolvedMeta = status?.items?.getOrNull(status.mediaItemIndex)?.metadata
              if (resolvedMeta != null && isInRoom && !isHost && allowParticipantControl) {
                val trackInfo =
                  TrackInfo(
                    id = resolvedMeta.id,
                    title = resolvedMeta.title,
                    artist = resolvedMeta.artists.joinToString(", ") { it.name },
                    album = resolvedMeta.album?.title,
                    duration = if (resolvedMeta.duration > 0) resolvedMeta.duration.toLong() * 1000 else 180000L,
                    thumbnail = resolvedMeta.thumbnailUrl,
                    suggestedBy = resolvedMeta.suggestedBy,
                  )
                client.sendHiddenGuestControl(
                  PlaybackActionPayload(
                    action = PlaybackActions.CHANGE_TRACK,
                    trackId = trackInfo.id,
                    position = 0L,
                    trackInfo = trackInfo,
                    serverTime = System.currentTimeMillis(),
                  ),
                )
              }
            }
            true
          }
        }
      } else {
        null
      }

    connection.onSeek = { position ->
      try {
        if (isHost && isInRoom && !isSyncing) {
          broadcastSeek(position)
        }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Error in onSeek")
      }
    }

    connection.onSkipPrevious = {
      try {
        if (isHost && isInRoom && !isSyncing) {
          Timber.tag(TAG).d("Host Skip Previous triggered")
          sendPlaybackActionWithSync {
            hostCommandDedup.recordHostBroadcast(PlaybackActions.SKIP_PREV)
            client.sendPlaybackAction(PlaybackActions.SKIP_PREV)
          }
        }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Error in onSkipPrevious")
      }
    }
    connection.onSkipNext = {
      try {
        if (isHost && isInRoom && !isSyncing) {
          Timber.tag(TAG).d("Host Skip Next triggered")
          sendPlaybackActionWithSync {
            hostCommandDedup.recordHostBroadcast(PlaybackActions.SKIP_NEXT)
            client.sendPlaybackAction(PlaybackActions.SKIP_NEXT)
          }
        }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Error in onSkipNext")
      }
    }
    connection.onRestartSong = {
      try {
        if (isHost && isInRoom && !isSyncing) {
          Timber.tag(TAG).d("Host Restart Song triggered (sending 1ms as 0ms workaround)")
          broadcastSeek(1L)
        }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Error in onRestartSong")
      }
    }

    if (isInRoom && isHost) {
      if (!playerListenerRegistered) {
        try {
          connection.player.addListener(playerListener)
          playerListenerRegistered = true
          Timber.tag(TAG).d("Added player listener as authoritative host")
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Failed to add player listener")
          playerListenerRegistered = false
        }
      }
      startQueueSyncObservation()
      startHeartbeat()
      startVolumeSyncObservation()
    } else {
      if (playerListenerRegistered) {
        try {
          connection.player.removeListener(playerListener)
          playerListenerRegistered = false
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Failed to remove player listener")
        }
      }
      stopQueueSyncObservation()
      stopHeartbeat()
      stopVolumeSyncObservation()
    }
    updateGuestMuteState()
  }

  private fun observePreferences() {
    scope.launch {
      context.dataStore.data
        .map {
          (try {
            it[ListenTogetherSyncVolumeKey]
          } catch (e: Exception) {
            null
          }) ?: true
        }
        .distinctUntilChanged()
        .collect { enabled -> syncHostVolumeEnabled.value = enabled }

      context.dataStore.data
        .map {
          (try {
            it[ListenTogetherSmartResyncKey]
          } catch (e: Exception) {
            null
          }) ?: true
        }
        .distinctUntilChanged()
        .collect { enabled -> smartResyncEnabled.value = enabled }
    }
  }

  fun initialize() {
    Timber.tag(TAG).d("Initializing ListenTogetherManager")
    eventCollectorJob?.cancel()
    eventCollectorJob = scope.launch {
      client.events.collect { event ->
        try {
          Timber.tag(TAG).d("Received event: $event")
          handleEvent(event)
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error handling event: $event")
        }
      }
    }

    scope.launch {
      role.collect { newRole ->
        try {
          val previousRole = lastRole
          lastRole = newRole
          refreshSyncCapabilities()
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error in role change handler")
        }
      }
    }

    scope.launch {
      roomState
        .map { it?.allowParticipantControl ?: false }
        .distinctUntilChanged()
        .collect { refreshSyncCapabilities() }
    }

    scope.launch {
      roomState
        .map { state ->
          state?.users
            ?.filter { it.isConnected }
            ?.map { "${it.userId.trim()}:${it.username}" }
            ?.sorted()
            .orEmpty()
        }
        .distinctUntilChanged()
        .collect { syncTogetherHours() }
    }
  }

  private fun handleEvent(event: ListenTogetherEvent) {
    when (event) {
      is ListenTogetherEvent.Connected -> {
        Timber.tag(TAG).d("Connected to server with userId: ${event.userId}")
      }
      is ListenTogetherEvent.RoomCreated -> {
        Timber.tag(TAG).d("Room created: ${event.roomCode}")
        try {

          val connection = playerConnection
          val player = connection?.player
          if (player != null && !playerListenerRegistered) {
            try {
              player.addListener(playerListener)
              playerListenerRegistered = true
              Timber.tag(TAG).d("Added player listener as host")
            } catch (e: Exception) {
              Timber.tag(TAG).e(e, "Failed to add player listener on room create")
            }
          }

          lastSyncedIsPlaying = player?.playWhenReady
          lastSyncedTrackId = player?.currentMediaItem?.mediaId

          player?.currentMetadata?.let { metadata ->
            Timber.tag(TAG).d("Room created with existing track: ${metadata.title}")

            sendTrackChangeInternal(metadata)

            val isPlaying = player.playWhenReady
            if (isPlaying) {
              lastSyncedIsPlaying = true
              val position = player.currentPosition
              Timber.tag(TAG).d("Host already playing on room create, sending PLAY at $position")
              sendPlaybackActionWithSync {
                client.sendPlaybackAction(PlaybackActions.PLAY, position = position)
              }
            }
          }
          startQueueSyncObservation()
          startHeartbeat()
          startVolumeSyncObservation()
          startFirestoreChatObservation(event.roomCode)
          activeRoomCodeForMembership = event.roomCode.trim().uppercase()
          onRoomJoined?.invoke(event.roomCode)
          syncTogetherHours()
          startTogetherCheckpointLoop()
          startIdleDisconnectMonitor()
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error handling RoomCreated event")
        }
      }
      is ListenTogetherEvent.JoinApproved -> {
        Timber.tag(TAG).d("Join approved for room: ${event.roomCode}")

        saveMuteStateOnJoin()
        startFirestoreChatObservation(event.roomCode)
        activeRoomCodeForMembership = event.roomCode.trim().uppercase()
        onRoomJoined?.invoke(event.roomCode)
        startIdleDisconnectMonitor()

        applyPlaybackState(
          currentTrack = event.state.currentTrack,
          isPlaying = event.state.isPlaying,
          position = event.state.position,
          queue = event.state.queue,
        )
        applyHostVolumeIfNeeded(event.state.volume)
        updateGuestMuteState()
      }
      is ListenTogetherEvent.PlaybackSync -> {
        Timber.tag(TAG).d("PlaybackSync received: ${event.action.action} (isHost=$isHost)")
        if (isHost) {
          handleHostGuestControl(
            senderUserId = null,
            action = event.action,
            fromPlaybackSyncFallback = true,
          )
        } else {
          handlePlaybackSync(event.action)
        }
      }
      is ListenTogetherEvent.UserJoined -> {
        Timber.tag(TAG).d("[SYNC] User joined: ${event.username}")
        activeRoomCodeForMembership?.let { onRoomMembersUpdated?.invoke(it) }
        syncTogetherHours()

        if (isHost) {
          try {
            val connection = playerConnection
            val player = connection?.player
            player?.currentMetadata?.let { metadata ->
              Timber.tag(TAG)
                .d("[SYNC] Sending current track to newly joined user: ${metadata.title}")
              sendTrackChangeInternal(metadata)

              if (player.playWhenReady) {
                val pos = player.currentPosition
                Timber.tag(TAG).d("[SYNC] Host playing, sending PLAY at $pos for new joiner")
                hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, metadata.id, pos)
                client.sendPlaybackAction(
                  PlaybackActions.PLAY,
                  position = pos,
                  serverTime = System.currentTimeMillis(),
                )
              }
            }
          } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Error handling UserJoined event")
          }
        }
      }
      is ListenTogetherEvent.BufferWait -> {
        Timber.tag(TAG).d("BufferWait: waiting for ${event.waitingFor.size} users")
      }
      is ListenTogetherEvent.BufferComplete -> {
        Timber.tag(TAG).d("BufferComplete for track: ${event.trackId}")
        if (!isHost && bufferingTrackId == event.trackId) {
          bufferCompleteReceivedForTrack = event.trackId
          applyPendingSyncIfReady()
        }
      }
      is ListenTogetherEvent.SyncStateReceived -> {
        Timber.tag(TAG)
          .d(
            "SyncStateReceived: playing=${event.state.isPlaying}, pos=${event.state.position}, track=${event.state.currentTrack?.id}",
          )
        if (isInRoom && !isHost) {
          handleSyncState(event.state)
        }
      }
      is ListenTogetherEvent.Kicked -> {
        Timber.tag(TAG).d("Kicked from room: ${event.reason}")
        cleanup()
      }
      is ListenTogetherEvent.Disconnected -> {
        Timber.tag(TAG).d("Disconnected from server")
      }
      is ListenTogetherEvent.Reconnecting -> {
        Timber.tag(TAG).d("Reconnecting: attempt ${event.attempt}/${event.maxAttempts}")
      }
      is ListenTogetherEvent.Reconnected -> {
        Timber.tag(TAG).d("Reconnected to room: ${event.roomCode}, isHost: ${event.isHost}")
        startFirestoreChatObservation(event.roomCode)
        activeRoomCodeForMembership = event.roomCode.trim().uppercase()
        onRoomJoined?.invoke(event.roomCode)
        try {

          val connection = playerConnection
          val player = connection?.player
          if (player != null && !playerListenerRegistered) {
            try {
              player.addListener(playerListener)
              playerListenerRegistered = true
              Timber.tag(TAG).d("Re-added player listener after reconnect")
            } catch (e: Exception) {
              Timber.tag(TAG).e(e, "Failed to re-add player listener after reconnect")
            }
          }

          if (event.isHost) {

            lastSyncedIsPlaying = player?.playWhenReady
            lastSyncedTrackId = player?.currentMediaItem?.mediaId

            val currentMetadata = player?.currentMetadata
            if (currentMetadata != null) {

              val serverTrackId = event.state.currentTrack?.id
              if (serverTrackId != currentMetadata.id) {
                Timber.tag(TAG)
                  .d(
                    "Reconnected as host, server track ($serverTrackId) differs from local (${currentMetadata.id}), syncing",
                  )
                sendTrackChangeInternal(currentMetadata)
              } else {
                Timber.tag(TAG)
                  .d("Reconnected as host, server already has current track $serverTrackId")
              }

              scope.launch {
                delay(500)
                try {
                  val currentPlayer = playerConnection?.player
                  if (currentPlayer?.playWhenReady == true) {
                    val pos = currentPlayer.currentPosition
                    Timber.tag(TAG).d("Reconnected host is playing, sending PLAY at $pos")
                    client.sendPlaybackAction(PlaybackActions.PLAY, position = pos)
                  }
                } catch (e: Exception) {
                  Timber.tag(TAG).e(e, "Error sending play state after reconnect")
                }
              }
            }
          } else {

            Timber.tag(TAG).d("Reconnected as guest, syncing to host's current state")
            applyPlaybackState(
              currentTrack = event.state.currentTrack,
              isPlaying = event.state.isPlaying,
              position = event.state.position,
              queue = event.state.queue,
              bypassBuffer = true,
            )
            applyHostVolumeIfNeeded(event.state.volume)

            scope.launch {
              delay(1000)
              if (isInRoom && !isHost && smartResyncEnabled.value) {
                Timber.tag(TAG).d("Requesting fresh sync after reconnect (Smart Resync)")
                requestSync()
              }
            }
          }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error handling Reconnected event")
        }
      }
      is ListenTogetherEvent.UserReconnected -> {
        Timber.tag(TAG).d("User reconnected: ${event.username}")
        activeRoomCodeForMembership?.let { onRoomMembersUpdated?.invoke(it) }
        syncTogetherHours()
      }
      is ListenTogetherEvent.UserDisconnected -> {
        Timber.tag(TAG).d("User temporarily disconnected: ${event.username}")
        syncTogetherHours()
      }
      is ListenTogetherEvent.HostChanged -> {
        Timber.tag(TAG).d("Host changed: new host is ${event.newHostName} (${event.newHostId})")
        hostCommandDedup.clear()
        refreshSyncCapabilities()

        val nowIsHost = event.newHostId == userId.value
        val myUid = userId.value?.trim()
        val connectedUsers = roomState.value?.users?.filter { it.isConnected }.orEmpty()
        val peerKeys =
          connectedUsers
            .filter { u -> myUid.isNullOrEmpty() || u.userId.trim() != myUid }
            .mapNotNull { u -> u.username.trim().lowercase().takeIf { it.isNotEmpty() } }
            .toSet()
        val playing = playerConnection?.player?.playWhenReady == true
        _togetherHours.value =
          togetherAccumulator.onHostChange(
            nowIsHost = nowIsHost,
            connectedParticipantCount = connectedUsers.size,
            isPlaying = playing,
            connectedPeerKeys = peerKeys,
          )
        if (nowIsHost) {
          startTogetherCheckpointLoop()
        } else {
          stopTogetherCheckpointLoop()
        }
        if (nowIsHost) {
          val player = playerConnection?.player
          val metadata = player?.currentMetadata
          if (metadata != null) {
            Timber.tag(TAG).d("New host sending current track: ${metadata.title}")
            sendTrackChangeInternal(metadata)

            if (player.playWhenReady) {
              val position = player.currentPosition
              Timber.tag(TAG).d("New host is playing, sending PLAY at $position")
              sendPlaybackActionWithSync {
                client.sendPlaybackAction(PlaybackActions.PLAY, position = position)
              }
            }
          }
        }
      }
      is ListenTogetherEvent.JoinRequestReceived -> {
        Timber.tag(TAG).d("Join request received from ${event.username}")
      }
      is ListenTogetherEvent.LocalSuggestionApproved -> {
        try {
          val mediaMetadata = event.payload.trackInfo.toMediaMetadata()
          val mediaItem = mediaMetadata.toMediaItem()
          playerConnection?.playNext(mediaItem)
          Timber.tag(TAG).d("Approved suggestion added to queue: ${mediaMetadata.title}")
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error adding approved suggestion to queue")
        }
      }
      is ListenTogetherEvent.ConnectionError -> {
        Timber.tag(TAG).e("Connection error: ${event.error}")
        cleanup()
      }
      is ListenTogetherEvent.ChatMessageReceived -> {
        if (ParticipantControlRouter.isReservedControlMessage(event.payload.message)) {
          return
        }
        Timber.tag(TAG).d("Chat message received from ${event.payload.username}")
        wsChatMessages.add(event.payload)
        publishMergedChatMessages()
      }
      is ListenTogetherEvent.GuestControlReceived -> {
        handleHostGuestControl(
          senderUserId = event.senderUserId,
          action = event.payload,
          fromPlaybackSyncFallback = false,
        )
      }
      is ListenTogetherEvent.RoomSettingsChanged -> {
        Timber.tag(TAG)
          .d("Room settings changed: allowParticipantControl=${event.allowParticipantControl}")
        refreshSyncCapabilities()
      }
      else -> {}
    }
  }

  private fun cleanup() {
    if (lastRole == RoomRole.GUEST) {
      restoreGuestMuteState()
    }
    if (playerListenerRegistered) {
      playerConnection?.player?.removeListener(playerListener)
      playerListenerRegistered = false
    }
    stopQueueSyncObservation()
    stopHeartbeat()
    stopVolumeSyncObservation()
    stopFirestoreChatObservation()
    stopTogetherCheckpointLoop()
    stopIdleDisconnectMonitor()
    hostCommandDedup.clear()
    _togetherHours.value = togetherAccumulator.endSession()
    val leavingRoomCode = activeRoomCodeForMembership ?: roomState.value?.roomCode?.trim()?.uppercase()
    activeRoomCodeForMembership = null
    if (!leavingRoomCode.isNullOrBlank()) {
      boundFriendsByRoom.remove(leavingRoomCode)
      onRoomLeft?.invoke(leavingRoomCode)
    }

    lastSyncedIsPlaying = null
    lastSyncedTrackId = null
    bufferingTrackId = null
    isSyncing = false
    bufferCompleteReceivedForTrack = null
    lastRole = RoomRole.NONE
    lastSyncActionTime = 0L
    lastSentSeekPos = -1L
    lastSentSeekTime = 0L
    ++currentTrackGeneration
    firestoreChatMessages = emptyList()
    wsChatMessages.clear()
    pendingLocalChatMessages.clear()
    seenMessageKeys.clear()
    isChatOpen = false
    _unreadChatCount.value = 0
    _chatMessages.value = emptyList()
  }

  private fun updateGuestMuteState() {

    val connection = playerConnection ?: return

    restoreGuestMuteState()
  }

  private fun saveMuteStateOnJoin() {
    val connection = playerConnection ?: return

    if (previousMuteState == null) {
      previousMuteState = connection.isMuted.value
      Timber.tag(TAG).d("Saved mute state on join: ${previousMuteState}")
    }
  }

  private fun restoreGuestMuteState() {
    val connection = playerConnection ?: return
    val savedState = previousMuteState

    if (savedState != null) {
      Timber.tag(TAG)
        .d(
          "Restoring mute state on leave: was muted=$savedState, currently muted=${connection.isMuted.value}",
        )
      connection.setMuted(savedState)
    } else {

      if (connection.isMuted.value) {
        Timber.tag(TAG).d("No saved mute state on leave, unmuting player as fallback")
        connection.setMuted(false)
      }
    }

    previousMuteState = null
    muteForcedByPreference = false
  }

  private fun applyHostVolumeIfNeeded(volume: Float?) {
    if (!syncHostVolumeEnabled.value || isHost || !isInRoom) return
    val connection = playerConnection ?: return
    val target = volume?.coerceIn(0f, 1f) ?: return
    connection.service.playerVolume.value = target
  }

  private fun applyPendingSyncIfReady() {
    val pending = pendingSyncState ?: return
    val pendingTrackId = pending.currentTrack?.id ?: bufferingTrackId ?: return
    val completeForTrack = bufferCompleteReceivedForTrack

    if (completeForTrack != pendingTrackId) return

    val connection = playerConnection ?: return
    val player = connection.player

    Timber.tag(TAG)
      .d(
        "Applying pending sync: track=$pendingTrackId, pos=${pending.position}, play=${pending.isPlaying}",
      )
    isSyncing = true

    val targetPos = pending.position
    val posDiff = kotlin.math.abs(player.currentPosition - targetPos)
    val willPlay = pending.isPlaying

    val tolerance =
      if (willPlay && player.playWhenReady) PLAYBACK_POSITION_TOLERANCE_MS
      else POSITION_TOLERANCE_MS

    if (posDiff > tolerance) {
      Timber.tag(TAG)
        .d(
          "Applying pending sync: seeking ${player.currentPosition} -> $targetPos (diff ${posDiff}ms > ${tolerance}ms)",
        )
      connection.seekTo(targetPos, onShownItem = false)
    } else {
      Timber.tag(TAG).d("Applying pending sync: skipping seek (diff ${posDiff}ms < ${tolerance}ms)")
    }

    if (willPlay && !player.playWhenReady) {
      Timber.tag(TAG).d("Applying pending sync: starting playback")
      connection.play()
    } else if (!willPlay && player.playWhenReady) {
      Timber.tag(TAG).d("Applying pending sync: pausing playback")
      connection.pause()
    }

    scope.launch {
      delay(200)
      isSyncing = false
    }

    bufferingTrackId = null
    pendingSyncState = null
    bufferCompleteReceivedForTrack = null
  }

  private fun compensateLatencyMs(basePos: Long, serverTime: Long?): Long {
    val now = System.currentTimeMillis()
    val offset =
      if (serverTime != null && kotlin.math.abs(now - serverTime) < 10_000L) {
        kotlin.math.max(0L, now - serverTime)
      } else {
        (client.latestRttMs / 2L).coerceAtLeast(0L)
      }
    return basePos + offset
  }

  private fun setPlaybackSpeedSafely(player: Player, speed: Float) {
    if (kotlin.math.abs(player.playbackParameters.speed - speed) > 0.001f) {
      player.setPlaybackParameters(player.playbackParameters.withSpeed(speed))
    }
  }

  private fun handleHostGuestControl(
    senderUserId: String?,
    action: PlaybackActionPayload,
    fromPlaybackSyncFallback: Boolean,
  ) {
    val cleanSenderId = senderUserId?.trim().orEmpty()
    android.util.Log.d(
      "ListenTogetherSync",
      "Host received control: sender=$cleanSenderId, action=${action.action}, fallback=$fromPlaybackSyncFallback, allow=$allowParticipantControl, isHost=$isHost",
    )
    if (!isHost || !allowParticipantControl) return

    if (!fromPlaybackSyncFallback) {
      val allowed =
        ParticipantControlRouter.canHostAcceptGuestControl(
          isHost = isHost,
          allowParticipantControl = allowParticipantControl,
          senderUserId = cleanSenderId,
          roomUsers = roomState.value?.users.orEmpty(),
        )
      if (!allowed) {
        android.util.Log.w(
          "ListenTogetherSync",
          "Ignored GuestControlReceived from non-participant or disconnected user: $cleanSenderId",
        )
        Timber.tag(TAG).w("Ignored GuestControlReceived from non-participant: $cleanSenderId")
        return
      }
    }

    val acquired =
      hostCommandDedup.tryAcquireGuestExecution(
        action = action.action,
        trackId = action.trackInfo?.id ?: action.trackId,
        position = action.position,
        isFromPlaybackSyncFallback = fromPlaybackSyncFallback,
      )
    if (!acquired) {
      android.util.Log.d(
        "ListenTogetherSync",
        "Suppressed duplicate/echo command on host: action=${action.action}, fallback=$fromPlaybackSyncFallback",
      )
      return
    }

    val connection = playerConnection ?: return
    val player = connection.player
    Timber.tag(TAG).d("Host executing guest control from ${cleanSenderId.ifEmpty { "relay" }}: ${action.action}")

    var deferClearSyncing = false
    isSyncing = true
    connection.allowInternalSync = true
    try {
      when (action.action) {
        PlaybackActions.PLAY -> {
          action.position?.let { pos ->
            val adjusted = compensateLatencyMs(pos, action.serverTime)
            if (kotlin.math.abs(player.currentPosition - adjusted) > 600L) {
              connection.seekTo(adjusted, onShownItem = false)
            }
          }
          connection.play()
          lastSyncedIsPlaying = true
          val broadcastPos = player.currentPosition
          val now = System.currentTimeMillis()
          hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, player.currentMediaItem?.mediaId, broadcastPos)
          client.sendPlaybackAction(
            PlaybackActions.PLAY,
            position = broadcastPos,
            serverTime = now,
          )
        }
        PlaybackActions.PAUSE -> {
          connection.pause()
          action.position?.let { pos ->
            if (kotlin.math.abs(player.currentPosition - pos) > 600L) {
              connection.seekTo(pos, onShownItem = false)
            }
          }
          lastSyncedIsPlaying = false
          val broadcastPos = player.currentPosition
          hostCommandDedup.recordHostBroadcast(PlaybackActions.PAUSE, player.currentMediaItem?.mediaId, broadcastPos)
          client.sendPlaybackAction(PlaybackActions.PAUSE, position = broadcastPos)
        }
        PlaybackActions.SEEK -> {
          val targetPos =
            if (action.position == 0L) 0L
            else compensateLatencyMs(action.position ?: 0L, action.serverTime)
          connection.seekTo(targetPos, onShownItem = false)
          val now = System.currentTimeMillis()
          hostCommandDedup.recordHostBroadcast(PlaybackActions.SEEK, player.currentMediaItem?.mediaId, targetPos)
          client.sendPlaybackAction(
            PlaybackActions.SEEK,
            position = targetPos,
            serverTime = now,
          )
        }
        PlaybackActions.SKIP_NEXT -> {
          deferClearSyncing = true
          connection.seekToNext()
          scope.launch {
            try {
              delay(150)
              player.currentMetadata?.let { meta ->
                lastSyncedTrackId = meta.id
                sendTrackChangeInternal(meta)
                if (player.playWhenReady) {
                  val pos = player.currentPosition
                  hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, meta.id, pos)
                  client.sendPlaybackAction(
                    PlaybackActions.PLAY,
                    position = pos,
                    serverTime = System.currentTimeMillis(),
                  )
                }
              }
            } finally {
              delay(150)
              isSyncing = false
            }
          }
        }
        PlaybackActions.SKIP_PREV -> {
          deferClearSyncing = true
          // Guest already resolved restart (>3s -> SEEK 0L) vs skip (SKIP_PREV).
          if (player.hasPreviousMediaItem()) {
            connection.skipToPreviousItem()
          } else {
            connection.seekTo(0L, onShownItem = false)
          }
          scope.launch {
            try {
              delay(150)
              player.currentMetadata?.let { meta ->
                lastSyncedTrackId = meta.id
                sendTrackChangeInternal(meta)
                if (player.playWhenReady) {
                  val pos = player.currentPosition
                  hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, meta.id, pos)
                  client.sendPlaybackAction(
                    PlaybackActions.PLAY,
                    position = pos,
                    serverTime = System.currentTimeMillis(),
                  )
                }
              }
            } finally {
              delay(150)
              isSyncing = false
            }
          }
        }
        PlaybackActions.CHANGE_TRACK -> {
          action.trackInfo?.let { track ->
            if (player.currentMediaItem?.mediaId != track.id) {
              val targetPos = action.position ?: 0L
              applyPlaybackState(
                currentTrack = track,
                isPlaying = true,
                position = targetPos,
                queue = action.queue,
                queueTitle = action.queueTitle,
                bypassBuffer = true,
              )
              lastSyncedTrackId = track.id
              lastSyncedIsPlaying = true
              hostCommandDedup.recordHostBroadcast(PlaybackActions.CHANGE_TRACK, track.id, targetPos)
              client.sendPlaybackAction(
                PlaybackActions.CHANGE_TRACK,
                trackInfo = track,
                queue = action.queue,
                queueTitle = action.queueTitle,
              )
              hostCommandDedup.recordHostBroadcast(PlaybackActions.PLAY, track.id, targetPos)
              client.sendPlaybackAction(
                PlaybackActions.PLAY,
                position = targetPos,
                serverTime = System.currentTimeMillis(),
              )
            }
          }
        }
        else -> {}
      }
    } finally {
      connection.allowInternalSync = false
      if (!deferClearSyncing) {
        scope.launch {
          delay(200)
          isSyncing = false
        }
      }
    }
  }

  private fun handlePlaybackSync(action: PlaybackActionPayload) {
    val connection = playerConnection
    if (connection == null) {
      Timber.tag(TAG).w("Cannot sync playback - no player connection")
      return
    }
    val player = connection.player

    Timber.tag(TAG).d("Handling playback sync: ${action.action}, position: ${action.position}")

    isSyncing = true
    connection.allowInternalSync = true

    try {
      when (action.action) {
        PlaybackActions.PLAY -> {
          val basePos = action.position ?: 0L
          val now = System.currentTimeMillis()
          val adjustedPos = compensateLatencyMs(basePos, action.serverTime)

          Timber.tag(TAG)
            .d("Guest: PLAY at position $adjustedPos, currently playing=${player.playWhenReady}")

          if (bufferingTrackId != null) {
            pendingSyncState =
              (pendingSyncState
                  ?: SyncStatePayload(
                    currentTrack = roomState.value?.currentTrack,
                    isPlaying = true,
                    position = adjustedPos,
                    lastUpdate = now,
                  ))
                .copy(isPlaying = true, position = adjustedPos, lastUpdate = now)
            applyPendingSyncIfReady()
            return
          }

          val signedDiff = adjustedPos - player.currentPosition
          val absDiff = kotlin.math.abs(signedDiff)
          val alreadyPlaying = player.playWhenReady

          if (
            alreadyPlaying &&
              absDiff < 250L &&
              (now - lastSyncActionTime) < SYNC_DEBOUNCE_THRESHOLD_MS
          ) {
            setPlaybackSpeedSafely(player, 1.0f)
            Timber.tag(TAG)
              .d("Guest: PLAY debounced - already playing and in sync (diff ${absDiff}ms)")
            return
          }

          if (alreadyPlaying) {
            when {
              absDiff > 4000L -> {
                setPlaybackSpeedSafely(player, 1.0f)
                Timber.tag(TAG)
                  .d(
                    "Guest: PLAY hard-seeking ${player.currentPosition} -> $adjustedPos (diff ${absDiff}ms > 4000ms)",
                  )
                connection.seekTo(adjustedPos, onShownItem = false)
              }
              absDiff in 600L..4000L -> {
                val nudge = if (signedDiff > 0L) 1.02f else 0.98f
                setPlaybackSpeedSafely(player, nudge)
                Timber.tag(TAG)
                  .d("Guest: PLAY nudging speed to $nudge (signedDiff=${signedDiff}ms)")
              }
              absDiff < 250L -> {
                setPlaybackSpeedSafely(player, 1.0f)
              }
            }
          } else {
            setPlaybackSpeedSafely(player, 1.0f)
            if (absDiff > POSITION_TOLERANCE_MS) {
              Timber.tag(TAG)
                .d(
                  "Guest: PLAY seeking while paused ${player.currentPosition} -> $adjustedPos (diff ${absDiff}ms)",
                )
              connection.seekTo(adjustedPos, onShownItem = false)
            }

            Timber.tag(TAG).d("Guest: Starting playback")
            connection.play()
          }
          lastSyncActionTime = now
        }
        PlaybackActions.PAUSE -> {
          val pos = action.position ?: 0L
          val now = System.currentTimeMillis()
          setPlaybackSpeedSafely(player, 1.0f)

          Timber.tag(TAG)
            .d("Guest: PAUSE at position $pos, currently playing=${player.playWhenReady}")

          if (bufferingTrackId != null) {
            pendingSyncState =
              (pendingSyncState
                  ?: SyncStatePayload(
                    currentTrack = roomState.value?.currentTrack,
                    isPlaying = false,
                    position = pos,
                    lastUpdate = now,
                  ))
                .copy(isPlaying = false, position = pos, lastUpdate = now)
            applyPendingSyncIfReady()
            return
          }

          val posDiff = kotlin.math.abs(player.currentPosition - pos)
          val alreadyPaused = !player.playWhenReady

          if (
            alreadyPaused &&
              posDiff < POSITION_TOLERANCE_MS &&
              (now - lastSyncActionTime) < SYNC_DEBOUNCE_THRESHOLD_MS
          ) {
            Timber.tag(TAG)
              .d("Guest: PAUSE debounced - already paused and in sync (diff ${posDiff}ms)")
            return
          }

          if (player.playWhenReady) {
            Timber.tag(TAG).d("Guest: Pausing playback")
            connection.pause()
          }

          if (posDiff > POSITION_TOLERANCE_MS) {
            Timber.tag(TAG)
              .d("Guest: PAUSE seeking ${player.currentPosition} -> $pos (diff ${posDiff}ms)")
            connection.seekTo(pos, onShownItem = false)
          } else {
            Timber.tag(TAG)
              .d("Guest: PAUSE skipping seek (diff ${posDiff}ms < ${POSITION_TOLERANCE_MS}ms)")
          }
          lastSyncActionTime = now
        }
        PlaybackActions.SEEK -> {
          val pos = compensateLatencyMs(action.position ?: 0L, action.serverTime)
          val now = System.currentTimeMillis()
          setPlaybackSpeedSafely(player, 1.0f)

          if (bufferingTrackId != null) {
            pendingSyncState =
              (pendingSyncState
                  ?: SyncStatePayload(
                    currentTrack = roomState.value?.currentTrack,
                    isPlaying = player.playWhenReady,
                    position = pos,
                    lastUpdate = now,
                  ))
                .copy(position = pos, lastUpdate = now)
            applyPendingSyncIfReady()
            return
          }

          if (kotlin.math.abs(player.currentPosition - pos) > 500L) {
            Timber.tag(TAG)
              .d("Guest: SEEK to $pos from ${player.currentPosition}")
            connection.seekTo(pos, onShownItem = false)
            lastSyncActionTime = now
          } else {
            Timber.tag(TAG).d("Guest: SEEK ignored (position diff <= 500ms)")
          }
        }
        PlaybackActions.CHANGE_TRACK -> {
          action.trackInfo?.let { track ->
            if (player.currentMediaItem?.mediaId == track.id) {
              Timber.tag(TAG).d("Guest: CHANGE_TRACK ignored, already on track ${track.id}")
              return@let
            }
            Timber.tag(TAG)
              .d("Guest: CHANGE_TRACK to ${track.title}, queue size=${action.queue?.size}")

            lastSyncActionTime = 0L
            setPlaybackSpeedSafely(player, 1.0f)

            if (action.queue != null && action.queue.isNotEmpty()) {
              val queueTitle = action.queueTitle
              applyPlaybackState(
                currentTrack = track,
                isPlaying = false,
                position = 0,
                queue = action.queue,
                queueTitle = queueTitle,
              )
            } else {

              bufferingTrackId = track.id
              syncToTrack(track, false, 0)
            }
          }
        }
        PlaybackActions.SKIP_NEXT -> {
          Timber.tag(TAG).d("Remote/Guest: SKIP_NEXT (isHost=$isHost)")
          connection.seekToNext()
          if (isHost && allowParticipantControl) {
            scope.launch {
              delay(150)
              player.currentMetadata?.let { meta ->
                lastSyncedTrackId = meta.id
                sendTrackChangeInternal(meta)
                if (player.playWhenReady) {
                  client.sendPlaybackAction(PlaybackActions.PLAY, position = player.currentPosition)
                }
              }
            }
          }
        }
        PlaybackActions.SKIP_PREV -> {
          Timber.tag(TAG).d("Remote/Guest: SKIP_PREV (isHost=$isHost)")
          connection.seekToPrevious()
          if (isHost && allowParticipantControl) {
            scope.launch {
              delay(150)
              player.currentMetadata?.let { meta ->
                lastSyncedTrackId = meta.id
                sendTrackChangeInternal(meta)
                if (player.playWhenReady) {
                  client.sendPlaybackAction(PlaybackActions.PLAY, position = player.currentPosition)
                }
              }
            }
          }
        }
        PlaybackActions.QUEUE_ADD -> {
          val track = action.trackInfo
          if (track == null) {
            Timber.tag(TAG).w("QUEUE_ADD missing trackInfo")
          } else {
            Timber.tag(TAG)
              .d("Guest: QUEUE_ADD ${track.title}, insertNext=${action.insertNext == true}")
            scope.launch(Dispatchers.IO) {
              YouTube.queue(listOf(track.id))
                .onSuccess { list ->
                  val mediaItem =
                    list
                      .firstOrNull()
                      ?.toMediaMetadata()
                      ?.copy(suggestedBy = track.suggestedBy)
                      ?.toMediaItem()
                  if (mediaItem != null) {
                    launch(Dispatchers.Main) {
                      connection.allowInternalSync = true
                      if (action.insertNext == true) {
                        connection.playNext(mediaItem)
                      } else {
                        connection.addToQueue(mediaItem)
                      }
                      connection.allowInternalSync = false
                    }
                  } else {
                    Timber.tag(TAG).w("QUEUE_ADD failed to resolve media item for ${track.id}")
                  }
                }
                .onFailure { Timber.tag(TAG).e(it, "QUEUE_ADD metadata fetch failed") }
            }
          }
        }
        PlaybackActions.QUEUE_REMOVE -> {
          val removeId = action.trackId
          if (removeId.isNullOrEmpty()) {
            Timber.tag(TAG).w("QUEUE_REMOVE missing trackId")
          } else {

            val startIndex = player.currentMediaItemIndex + 1
            var removeIndex = -1
            val total = player.mediaItemCount
            for (i in startIndex until total) {
              val id = player.getMediaItemAt(i).mediaId
              if (id == removeId) {
                removeIndex = i
                break
              }
            }
            if (removeIndex >= 0) {
              Timber.tag(TAG).d("Guest: QUEUE_REMOVE index=$removeIndex id=$removeId")
              player.removeMediaItem(removeIndex)
            } else {
              Timber.tag(TAG).w("QUEUE_REMOVE id not found in queue: $removeId")
            }
          }
        }
        PlaybackActions.QUEUE_CLEAR -> {
          val currentIndex = player.currentMediaItemIndex
          val count = player.mediaItemCount
          val itemsAfter = count - (currentIndex + 1)
          if (itemsAfter > 0) {
            Timber.tag(TAG).d("Guest: QUEUE_CLEAR removing $itemsAfter items after current")
            player.removeMediaItems(currentIndex + 1, count - (currentIndex + 1))
          }
        }
        PlaybackActions.SET_VOLUME -> {
          applyHostVolumeIfNeeded(action.volume)
        }
        PlaybackActions.SYNC_QUEUE -> {
          val queue = action.queue
          val queueTitle = action.queueTitle
          if (queue != null) {
            Timber.tag(TAG).d("Guest: SYNC_QUEUE size=${queue.size}")

            activeSyncJob?.cancel()

            scope.launch(Dispatchers.Main) {
              if (playerConnection !== connection) return@launch
              val player = connection.player

              val mediaItems = queue.map { track -> track.toMediaMetadata().toMediaItem() }

              val currentId = player.currentMediaItem?.mediaId
              var newIndex = -1
              if (currentId != null) {
                newIndex = mediaItems.indexOfFirst { it.mediaId == currentId }
              }

              val currentPos = player.currentPosition
              val wasPlaying = player.isPlaying

              connection.allowInternalSync = true
              if (newIndex != -1) {
                player.setMediaItems(mediaItems, newIndex, currentPos)
              } else {
                player.setMediaItems(mediaItems)
              }
              connection.allowInternalSync = false

              if (wasPlaying && !player.isPlaying) {
                connection.play()
              }

              try {
                connection.service.queueTitle = queueTitle
              } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to set queue title during SYNC_QUEUE")
              }
            }
          }
        }
      }
    } finally {
      connection.allowInternalSync = false
      scope.launch {
        delay(200)
        isSyncing = false
      }
    }
  }

  private fun handleSyncState(state: SyncStatePayload) {
    val now = System.currentTimeMillis()
    val adjustedPos =
      if (state.isPlaying) {
        state.position + kotlin.math.max(0L, now - state.lastUpdate)
      } else {
        state.position
      }

    Timber.tag(TAG)
      .d(
        "handleSyncState: playing=${state.isPlaying}, pos=${state.position} -> adj=$adjustedPos, track=${state.currentTrack?.id}",
      )

    applyPlaybackState(
      currentTrack = state.currentTrack,
      isPlaying = state.isPlaying,
      position = adjustedPos,
      queue = state.queue,
      bypassBuffer = true,
    )
    applyHostVolumeIfNeeded(state.volume)
  }

  private fun applyPlaybackState(
    currentTrack: TrackInfo?,
    isPlaying: Boolean,
    position: Long,
    queue: List<TrackInfo>?,
    queueTitle: String? = null,
    bypassBuffer: Boolean = false,
  ) {
    val connection = playerConnection
    if (connection == null) {
      Timber.tag(TAG).w("Cannot apply playback state - no player")
      return
    }
    val player = connection.player

    Timber.tag(TAG)
      .d(
        "Applying playback state: track=${currentTrack?.id}, pos=$position, queue=${queue?.size}, bypassBuffer=$bypassBuffer",
      )

    activeSyncJob?.cancel()

    if (currentTrack == null) {
      Timber.tag(TAG).d("No track in state, pausing")
      val generation = ++currentTrackGeneration
      scope.launch(Dispatchers.Main) {
        if (currentTrackGeneration != generation) {
          Timber.tag(TAG)
            .d("Skipping stale track generation: $generation vs current $currentTrackGeneration")
          return@launch
        }

        if (playerConnection !== connection) return@launch
        isSyncing = true
        connection.allowInternalSync = true
        if (queue != null && queue.isNotEmpty()) {
          val mediaItems = queue.map { it.toMediaMetadata().toMediaItem() }
          player.setMediaItems(mediaItems)
        } else if (queue != null) {
          player.clearMediaItems()
        }
        connection.pause()
        try {
          connection.service.queueTitle = queueTitle
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Failed to set queue title for empty state")
        }
        connection.allowInternalSync = false
        isSyncing = false
      }
      return
    }

    bufferingTrackId = currentTrack.id
    val generation = ++currentTrackGeneration

    scope.launch(Dispatchers.Main) {
      if (currentTrackGeneration != generation) {
        Timber.tag(TAG)
          .d(
            "Skipping stale track generation: $generation vs current $currentTrackGeneration (track ${currentTrack.id})",
          )
        return@launch
      }

      if (playerConnection !== connection) return@launch
      isSyncing = true
      connection.allowInternalSync = true

      try {

        if (currentTrackGeneration != generation) {
          Timber.tag(TAG)
            .d(
              "Stale generation detected before setMediaItems: $generation vs $currentTrackGeneration",
            )
          return@launch
        }

        if (queue != null && queue.isNotEmpty()) {
          val mediaItems = queue.map { it.toMediaMetadata().toMediaItem() }

          var startIndex = mediaItems.indexOfFirst { it.mediaId == currentTrack.id }
          if (startIndex == -1) {
            Timber.tag(TAG)
              .w("Current track ${currentTrack.id} not found in queue, defaulting to 0")
            val singleItem = currentTrack.toMediaMetadata().toMediaItem()

            player.setMediaItems(listOf(singleItem), 0, position)
          } else {
            player.setMediaItems(mediaItems, startIndex, position)
          }
        } else {

          Timber.tag(TAG).d("No queue in state, loading single track")

          val item = currentTrack.toMediaMetadata().toMediaItem()
          player.setMediaItems(listOf(item), 0, position)
        }

        connection.seekTo(position, onShownItem = false)

        try {
          connection.service.queueTitle = queueTitle ?: "Listen Together"
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Failed to set queue title during applyPlaybackState")
        }

        if (bypassBuffer) {

          Timber.tag(TAG).d("Bypass buffer: immediately applying play=$isPlaying at pos=$position")

          var attempts = 0
          while (player.playbackState != Player.STATE_READY && attempts < 100) {
            delay(50)
            attempts++
          }
          if (player.playbackState == Player.STATE_READY) {
            Timber.tag(TAG).d("Player ready after ${attempts * 50}ms, seeking to $position")
            player.seekTo(position)
            if (isPlaying) {
              connection.play()
              Timber.tag(TAG).d("Bypass: PLAY issued")
            } else {
              connection.pause()
              Timber.tag(TAG).d("Bypass: PAUSE issued")
            }
          } else {
            Timber.tag(TAG).w("Player not ready after 5s timeout during bypass sync")
          }

          pendingSyncState = null
          bufferingTrackId = null
          bufferCompleteReceivedForTrack = null
        } else {

          connection.pause()
          pendingSyncState =
            SyncStatePayload(
              currentTrack = currentTrack,
              isPlaying = isPlaying,
              position = position,
              lastUpdate = System.currentTimeMillis(),
            )
          applyPendingSyncIfReady()
          client.sendBufferReady(currentTrack.id)
        }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Error applying playback state")
      } finally {
        connection.allowInternalSync = false
        delay(200)
        isSyncing = false
      }
    }
  }

  private fun syncToTrack(track: TrackInfo, shouldPlay: Boolean, position: Long) {
    Timber.tag(TAG).d("syncToTrack: ${track.title}, play: $shouldPlay, pos: $position")

    bufferingTrackId = track.id
    val generation = currentTrackGeneration

    activeSyncJob?.cancel()
    activeSyncJob =
      scope.launch(Dispatchers.IO) {
        try {

          if (currentTrackGeneration != generation) {
            Timber.tag(TAG)
              .d(
                "Skipping stale syncToTrack for ${track.id} (generation $generation vs $currentTrackGeneration)",
              )
            isSyncing = false
            return@launch
          }

          YouTube.queue(listOf(track.id))
            .onSuccess { queue ->
              Timber.tag(TAG).d("Got queue for track ${track.id}")
              launch(Dispatchers.Main) {
                if (currentTrackGeneration != generation) {
                  Timber.tag(TAG)
                    .d(
                      "Skipping stale track application for ${track.id} (generation $generation vs $currentTrackGeneration)",
                    )
                  isSyncing = false
                  return@launch
                }

                val connection =
                  playerConnection
                    ?: run {
                      isSyncing = false
                      return@launch
                    }
                if (playerConnection !== connection) {
                  isSyncing = false
                  return@launch
                }
                isSyncing = true

                connection.allowInternalSync = true
                connection.playQueue(
                  YouTubeQueue(
                    endpoint = WatchEndpoint(videoId = track.id),
                    preloadItem = queue.firstOrNull()?.toMediaMetadata(),
                  ),
                )
                try {
                  connection.service.queueTitle = "Listen Together"
                } catch (e: Exception) {
                  Timber.tag(TAG).e(e, "Failed to set queue title")
                }
                connection.allowInternalSync = false

                var waitCount = 0
                while (waitCount < 40) {

                  if (currentTrackGeneration != generation) {
                    Timber.tag(TAG)
                      .d(
                        "Generation changed while waiting for player ready - aborting sync for ${track.id}",
                      )
                    isSyncing = false
                    return@launch
                  }
                  try {
                    val player = connection.player
                    if (player.playbackState == Player.STATE_READY) {
                      Timber.tag(TAG).d("Player ready after ${waitCount * 50}ms")
                      break
                    }
                  } catch (e: Exception) {
                    Timber.tag(TAG).e(e, "Error checking player state")
                    break
                  }
                  delay(50)
                  waitCount++
                }

                connection.pause()

                pendingSyncState =
                  SyncStatePayload(
                    currentTrack = track,
                    isPlaying = shouldPlay,
                    position = position,
                    lastUpdate = System.currentTimeMillis(),
                  )

                applyPendingSyncIfReady()

                client.sendBufferReady(track.id)
                Timber.tag(TAG)
                  .d(
                    "Sent buffer ready for ${track.id}, pending sync stored: pos=$position, play=$shouldPlay",
                  )

                delay(100)
                isSyncing = false
              }
            }
            .onFailure { e ->
              Timber.tag(TAG).e(e, "Failed to load track ${track.id}")
              playerConnection?.allowInternalSync = false
              isSyncing = false
            }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error syncing to track")
          playerConnection?.allowInternalSync = false
          isSyncing = false
        }
      }
  }

  fun connect() {
    Timber.tag(TAG).d("Connecting to server")
    client.connect()
  }

  fun disconnect() {
    Timber.tag(TAG).d("Disconnecting from server")
    cleanup()
    client.disconnect()
  }

  fun createRoom(username: String) {
    Timber.tag(TAG).d("Creating room with username: $username")
    client.createRoom(username)
  }

  fun joinRoom(roomCode: String, username: String) {
    Timber.tag(TAG).d("Joining room $roomCode as $username")
    client.joinRoom(roomCode, username)
  }

  fun leaveRoom() {
    Timber.tag(TAG).d("Leaving room")
    cleanup()
    client.leaveRoom()
  }

  fun approveJoin(userId: String) = client.approveJoin(userId)

  fun rejectJoin(userId: String, reason: String? = null) = client.rejectJoin(userId, reason)

  fun kickUser(userId: String, reason: String? = null) = client.kickUser(userId, reason)

  fun blockUser(username: String) = client.blockUser(username)

  fun unblockUser(username: String) = client.unblockUser(username)

  fun getBlockedUsernames(): Set<String> = blockedUsernames.value

  fun transferHost(newHostId: String) = client.transferHost(newHostId)

  fun updateRoomSettings(allowParticipantControl: Boolean) {
    client.updateRoomSettings(allowParticipantControl)
    refreshSyncCapabilities()
  }

  fun sendTrackChange(metadata: MediaMetadata) {
    if (!isHost || isSyncing) return
    sendTrackChangeInternal(metadata)
  }

  private fun sendTrackChangeInternal(metadata: MediaMetadata) {
    if (!isHost) return

    val durationMs = if (metadata.duration > 0) metadata.duration.toLong() * 1000 else 180000L

    val trackInfo =
      TrackInfo(
        id = metadata.id,
        title = metadata.title,
        artist = metadata.artists.joinToString(", ") { it.name },
        album = metadata.album?.title,
        duration = durationMs,
        thumbnail = metadata.thumbnailUrl,
        suggestedBy = metadata.suggestedBy,
      )

    Timber.tag(TAG).d("Sending track change: ${trackInfo.title}, duration: $durationMs")

    val currentQueue =
      try {
        playerConnection?.queueWindows?.value?.map { it.toTrackInfo() }
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Failed to get current queue")
        null
      }
    val currentTitle =
      try {
        playerConnection?.queueTitle?.value
      } catch (e: Exception) {
        Timber.tag(TAG).e(e, "Failed to get current title")
        null
      }

    sendPlaybackActionWithSync {
      hostCommandDedup.recordHostBroadcast(PlaybackActions.CHANGE_TRACK, trackInfo.id, 0L)
      client.sendPlaybackAction(
        PlaybackActions.CHANGE_TRACK,
        queueTitle = currentTitle,
        trackInfo = trackInfo,
        queue = currentQueue,
      )
    }
  }

  private fun startQueueSyncObservation() {
    if (queueObserverJob?.isActive == true) return

    Timber.tag(TAG).d("Starting queue sync observation")
    queueObserverJob = scope.launch {
      playerConnection
        ?.queueWindows
        ?.map { windows -> windows.map { it.toTrackInfo() } }
        ?.distinctUntilChanged()
        ?.collectLatest { tracks ->
          if (!isHost || !isInRoom || isSyncing) return@collectLatest

          delay(500)

          Timber.tag(TAG).d("Sending SYNC_QUEUE with ${tracks.size} items")
          val queueTitle =
            try {
              playerConnection?.queueTitle?.value
            } catch (e: Exception) {
              Timber.tag(TAG).e(e, "Failed to get queue title")
              null
            }
          sendPlaybackActionWithSync {
            client.sendPlaybackAction(
              PlaybackActions.SYNC_QUEUE,
              queueTitle = queueTitle,
              queue = tracks,
            )
          }
        }
    }
  }

  private fun startVolumeSyncObservation() {
    if (volumeObserverJob?.isActive == true) return

    Timber.tag(TAG).d("Starting volume sync observation")
    volumeObserverJob = scope.launch {
      playerConnection?.service?.playerVolume?.collectLatest { volume ->
        if (!isHost || !isInRoom || !syncHostVolumeEnabled.value) return@collectLatest

        val normalized = volume.coerceIn(0f, 1f)
        val last = lastSyncedVolume
        if (last != null && kotlin.math.abs(last - normalized) < 0.01f) return@collectLatest

        lastSyncedVolume = normalized
        client.sendPlaybackAction(PlaybackActions.SET_VOLUME, volume = normalized)
      }
    }
  }

  private fun stopVolumeSyncObservation() {
    volumeObserverJob?.cancel()
    volumeObserverJob = null
    lastSyncedVolume = null
  }

  private fun androidx.media3.common.Timeline.Window.toTrackInfo(): TrackInfo {
    val metadata =
      mediaItem.metadata ?: return TrackInfo("unknown", "Unknown", "Unknown", "", 0, "")
    val durationMs = if (metadata.duration > 0) metadata.duration.toLong() * 1000 else 180000L
    return TrackInfo(
      id = metadata.id,
      title = metadata.title,
      artist = metadata.artists.joinToString(", ") { it.name },
      album = metadata.album?.title,
      duration = durationMs,
      thumbnail = metadata.thumbnailUrl,
      suggestedBy = metadata.suggestedBy,
    )
  }

  private fun stopQueueSyncObservation() {
    queueObserverJob?.cancel()
    queueObserverJob = null
  }

  private fun TrackInfo.toMediaMetadata(): MediaMetadata {
    return MediaMetadata(
      id = id,
      title = title,
      artists = listOf(Artist(id = "", name = artist)),
      album = if (album != null) Album(id = "", title = album) else null,
      duration = (duration / 1000).toInt(),
      thumbnailUrl = thumbnail,
      suggestedBy = suggestedBy,
    )
  }

  fun requestSync() {
    if (!isInRoom || isHost) {
      Timber.tag(TAG)
        .d("requestSync: not applicable (isInRoom=$isInRoom, isHost=$isHost)")
      return
    }
    Timber.tag(TAG).d("Requesting sync from server")
    client.requestSync()
  }

  fun clearLogs() = client.clearLogs()

  fun suggestTrack(track: TrackInfo) = client.suggestTrack(track)

  fun approveSuggestion(suggestionId: String) {
    if (!isHost) return
    client.approveSuggestion(suggestionId)
  }

  fun rejectSuggestion(suggestionId: String, reason: String? = null) =
    client.rejectSuggestion(suggestionId, reason)

  fun forceReconnect() {
    Timber.tag(TAG).d("Forcing reconnection")
    client.forceReconnect()
  }

  fun getPersistedRoomCode(): String? = client.getPersistedRoomCode()

  fun getSessionAge(): Long = client.getSessionAge()

  private var heartbeatJob: Job? = null

  private fun startHeartbeat() {
    if (heartbeatJob?.isActive == true) return
    heartbeatJob = scope.launch {
      while (heartbeatJob?.isActive == true && isInRoom && isHost) {
        delay(10000L)
        playerConnection?.player?.let { player ->
          if (player.playWhenReady && player.playbackState == Player.STATE_READY) {
            val pos = player.currentPosition
            Timber.tag(TAG).d("Host heartbeat: sending PLAY at pos $pos")
            hostCommandDedup.recordHostBroadcast(
              PlaybackActions.PLAY,
              player.currentMediaItem?.mediaId,
              pos,
            )
            client.sendPlaybackAction(
              PlaybackActions.PLAY,
              position = pos,
              serverTime = System.currentTimeMillis(),
            )
          }
        }
      }
    }
    Timber.tag(TAG).d("Host heartbeat started (10s interval)")
  }

  private fun stopHeartbeat() {
    heartbeatJob?.cancel()
    heartbeatJob = null
    Timber.tag(TAG).d("Host heartbeat stopped")
  }

  private val idleGuard = echo.music.iad1tya.listentogether.ListenTogetherIdleGuard()
  private var idleDisconnectJob: Job? = null
  private val _idleDisconnectNotice = MutableStateFlow<String?>(null)
  val idleDisconnectNotice = _idleDisconnectNotice.asStateFlow()

  fun clearIdleDisconnectNotice() {
    _idleDisconnectNotice.value = null
  }

  private fun isRoomPlaybackActive(): Boolean {
    val player = playerConnection?.player ?: return false
    return player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
  }

  private fun refreshIdleGuard() {
    idleGuard.onStateChanged(
      inRoom = isInRoom,
      isPlaying = isRoomPlaybackActive(),
      nowMs = android.os.SystemClock.elapsedRealtime(),
    )
  }

  private fun startIdleDisconnectMonitor() {
    idleDisconnectJob?.cancel()
    idleGuard.reset()
    _idleDisconnectNotice.value = null
    idleGuard.onStateChanged(
      inRoom = isInRoom,
      isPlaying = isRoomPlaybackActive(),
      nowMs = android.os.SystemClock.elapsedRealtime(),
    )
    idleDisconnectJob = scope.launch {
      while (isInRoom) {
        delay(5_000L)
        if (!isInRoom) break
        val active = isRoomPlaybackActive()
        if (idleGuard.shouldDisconnect(isInRoom, active, android.os.SystemClock.elapsedRealtime())) {
          val notice = "Room disconnected after 5 minutes with no song playing."
          Timber.tag(TAG).i(notice)
          _idleDisconnectNotice.value = notice
          kotlinx.coroutines.withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(context, notice, android.widget.Toast.LENGTH_LONG).show()
          }
          leaveRoom()
          break
        }
      }
    }
  }

  private fun stopIdleDisconnectMonitor() {
    idleDisconnectJob?.cancel()
    idleDisconnectJob = null
    idleGuard.reset()
  }

  private fun currentChatUserId(): String =
    userId.value ?: FirebaseAuth.getInstance().currentUser?.uid ?: "local"

  private fun messageDedupKey(msg: ChatMessagePayload): String {
    val bucket = msg.timestamp / 15_000L
    return "${msg.userId}|${msg.message.trim()}|$bucket"
  }

  fun setChatOpen(open: Boolean) {
    isChatOpen = open
    if (open) {
      markChatRead()
    }
  }

  fun markChatRead() {
    _unreadChatCount.value = 0
    seenMessageKeys.addAll(_chatMessages.value.map { messageDedupKey(it) })
  }

  private fun publishMergedChatMessages() {
    val myUid = currentChatUserId()
    val merged = linkedMapOf<String, ChatMessagePayload>()

    fun addMessage(msg: ChatMessagePayload) {
      val key = messageDedupKey(msg)
      val existing = merged[key]
      if (existing == null) {
        merged[key] = msg
      } else if (existing.replyTo == null && msg.replyTo != null) {
        merged[key] = existing.copy(replyTo = msg.replyTo)
      }
    }

    // Prefer Firestore order/timestamps first, then merge any WS-only and pending local messages
    firestoreChatMessages.forEach(::addMessage)
    wsChatMessages.forEach(::addMessage)

    // Drop optimistic local copies that have now arrived from Firestore or WS
    val confirmedKeys = merged.keys.toSet()
    pendingLocalChatMessages.removeAll { messageDedupKey(it) in confirmedKeys }
    pendingLocalChatMessages.forEach(::addMessage)

    val sorted = merged.values.sortedBy { it.timestamp }
    val newKeys = sorted.map { messageDedupKey(it) }

    if (isChatOpen) {
      seenMessageKeys.addAll(newKeys)
      _unreadChatCount.value = 0
    } else {
      var newlyUnread = 0
      for (msg in sorted) {
        val key = messageDedupKey(msg)
        if (seenMessageKeys.add(key)) {
          val isMine =
            msg.userId == myUid ||
              msg.userId == userId.value ||
              msg.userId == FirebaseAuth.getInstance().currentUser?.uid
          if (!isMine) {
            newlyUnread++
            _incomingRoomChat.tryEmit(msg)
          }
        }
      }
      if (newlyUnread > 0) {
        _unreadChatCount.value += newlyUnread
      }
    }

    _chatMessages.value = sorted
  }

  private fun ensureFirebaseAuthForChat(onReady: () -> Unit) {
    val auth = FirebaseAuth.getInstance()
    if (auth.currentUser != null) {
      onReady()
      return
    }
    if (authSignInInProgress) return
    authSignInInProgress = true
    auth.signInAnonymously()
      .addOnSuccessListener {
        authSignInInProgress = false
        onReady()
      }
      .addOnFailureListener { err ->
        authSignInInProgress = false
        Timber.tag(TAG).w(err, "Anonymous Firebase Auth sign-in failed for room chat; WS relay remains active")
      }
  }

  private fun startFirestoreChatObservation(roomCode: String) {
    val cleanCode = roomCode.trim()
    if (cleanCode.isEmpty()) return
    if (activeChatRoomCode == cleanCode && chatListenerReg != null) return
    stopFirestoreChatObservation()
    activeChatRoomCode = cleanCode

    val attachListener = {
      if (activeChatRoomCode == cleanCode && chatListenerReg == null) {
        try {
          chatListenerReg =
            FirebaseFirestore.getInstance()
              .collection("rooms")
              .document(cleanCode)
              .collection("messages")
              .orderBy("timestamp", Query.Direction.ASCENDING)
              .addSnapshotListener { snap, err ->
                if (err != null) {
                  Timber.tag(TAG).w(err, "Firestore room chat listener error for $cleanCode")
                  return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                firestoreChatMessages =
                  snap.documents.mapNotNull { doc ->
                    val text = doc.getString("text") ?: return@mapNotNull null
                    if (ParticipantControlRouter.isReservedControlMessage(text)) {
                      return@mapNotNull null
                    }
                    val senderUid = doc.getString("senderUid") ?: ""
                    val senderName = doc.getString("senderName") ?: "Listener"
                    val ts =
                      doc.getTimestamp("timestamp")?.toDate()?.time ?: System.currentTimeMillis()
                    val replyUser = doc.getString("replyToUsername")
                    val replyText = doc.getString("replyToMessage")
                    val replyTo =
                      if (!replyUser.isNullOrBlank() && !replyText.isNullOrBlank()) {
                        RepliedMessage(replyUser, replyText)
                      } else {
                        null
                      }
                    ChatMessagePayload(
                      userId = senderUid,
                      username = senderName,
                      message = text,
                      timestamp = ts,
                      replyTo = replyTo,
                    )
                  }
                publishMergedChatMessages()
              }
          Timber.tag(TAG).d("Started Firestore chat listener for room $cleanCode")
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Failed to start Firestore room chat listener")
        }
      }
    }

    if (FirebaseAuth.getInstance().currentUser != null) {
      attachListener()
    } else {
      ensureFirebaseAuthForChat { attachListener() }
    }
  }

  private fun stopFirestoreChatObservation() {
    chatListenerReg?.remove()
    chatListenerReg = null
    activeChatRoomCode = null
  }

  fun sendChatMessage(message: String, replyTo: RepliedMessage? = null) {
    val text = message.trim()
    if (text.isEmpty()) return

    val myUid = currentChatUserId()
    val myName =
      roomState.value?.users?.firstOrNull { it.userId == userId.value }?.username
        ?: FirebaseAuth.getInstance().currentUser?.displayName
        ?: "Me"
    val now = System.currentTimeMillis()

    // Optimistic local UI insertion so sent messages show up immediately without duplicates
    val optimistic =
      ChatMessagePayload(
        userId = myUid,
        username = myName,
        message = text,
        timestamp = now,
        replyTo = replyTo,
      )
    seenMessageKeys.add(messageDedupKey(optimistic))
    pendingLocalChatMessages.add(optimistic)
    publishMergedChatMessages()

    // Primary: write to Cloud Firestore rooms/{roomCode}/messages
    val roomCode = roomState.value?.roomCode ?: activeChatRoomCode
    if (!roomCode.isNullOrBlank()) {
      val writeMessage = {
        try {
          val docRef =
            FirebaseFirestore.getInstance()
              .collection("rooms")
              .document(roomCode)
              .collection("messages")
              .document()
          val data =
            mutableMapOf<String, Any>(
              "id" to docRef.id,
              "senderUid" to myUid,
              "senderName" to myName,
              "text" to text,
              "timestamp" to FieldValue.serverTimestamp(),
            )
          if (replyTo != null) {
            data["replyToUsername"] = replyTo.username
            data["replyToMessage"] = replyTo.message
          }
          docRef.set(data).addOnFailureListener { err ->
            Timber.tag(TAG).w(err, "Failed to write chat message to Firestore")
          }
        } catch (e: Exception) {
          Timber.tag(TAG).e(e, "Error sending Firestore room chat message")
        }
      }
      if (FirebaseAuth.getInstance().currentUser != null) {
        writeMessage()
      } else {
        ensureFirebaseAuthForChat { writeMessage() }
      }
    }

    // Secondary: WebSocket relay for instant two-way delivery
    runCatching { client.sendChatMessage(text, replyTo) }
  }

  private fun syncTogetherHours() {
    val myUid = userId.value?.trim()
    val connectedUsers = roomState.value?.users?.filter { it.isConnected }.orEmpty()
    val peerKeys =
      connectedUsers
        .filter { u -> myUid.isNullOrEmpty() || u.userId.trim() != myUid }
        .mapNotNull { u -> u.username.trim().lowercase().takeIf { it.isNotEmpty() } }
        .toSet()
    val playing = playerConnection?.player?.playWhenReady == true
    _togetherHours.value =
      togetherAccumulator.updateState(
        isHost = isHost,
        connectedParticipantCount = connectedUsers.size,
        isPlaying = playing,
        connectedPeerKeys = peerKeys,
      )
  }

  private fun startTogetherCheckpointLoop() {
    togetherCheckpointJob?.cancel()
    togetherCheckpointJob =
      scope.launch {
        while (isInRoom && isHost) {
          delay(TogetherSessionAccumulator.CHECKPOINT_INTERVAL_MS)
          _togetherHours.value = togetherAccumulator.checkpoint()
        }
      }
  }

  private fun stopTogetherCheckpointLoop() {
    togetherCheckpointJob?.cancel()
    togetherCheckpointJob = null
  }
}

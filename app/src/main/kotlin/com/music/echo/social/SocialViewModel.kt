package echo.music.iad1tya.social

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SocialViewModel
@Inject
constructor(
  private val repository: SocialRepository,
  private val firebaseAuthManager: FirebaseAuthManager,
) : ViewModel() {

  private val _uid = MutableStateFlow(repository.currentUid)
  val uid: StateFlow<String?> = _uid.asStateFlow()

  private val _currentUser = MutableStateFlow<SocialUser?>(null)
  val currentUser: StateFlow<SocialUser?> = _currentUser.asStateFlow()

  private val _isLoading = MutableStateFlow(false)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  private val _needsOnboarding = MutableStateFlow(false)
  val needsOnboarding: StateFlow<Boolean> = _needsOnboarding.asStateFlow()

  private val _friends = MutableStateFlow<List<FriendEntry>>(emptyList())
  val friends: StateFlow<List<FriendEntry>> = _friends.asStateFlow()

  private val _rawMusicStatuses = MutableStateFlow<Map<String, MusicStatus>>(emptyMap())
  private val _musicStatusesUnavailable = MutableStateFlow<String?>(null)
  val musicStatusesUnavailable: StateFlow<String?> = _musicStatusesUnavailable.asStateFlow()

  val musicStatuses: StateFlow<Map<String, MusicStatus>> =
    combine(_rawMusicStatuses, _friends, _uid) { raw, friendList, myUid ->
      val acceptedIds = friendList.mapTo(hashSetOf()) { it.friendUid }
      filterVisibleStatuses(
        raw = raw,
        ownerUid = myUid,
        acceptedFriendIds = acceptedIds,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

  private val _incomingRequests = MutableStateFlow<List<FriendRequest>>(emptyList())
  val incomingRequests: StateFlow<List<FriendRequest>> = _incomingRequests.asStateFlow()

  private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
  val chats: StateFlow<List<ChatSummary>> = _chats.asStateFlow()

  private val _searchResults = MutableStateFlow<List<SocialUser>>(emptyList())
  val searchResults: StateFlow<List<SocialUser>> = _searchResults.asStateFlow()

  private val _isSearching = MutableStateFlow(false)
  val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

  private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

  private val _errorMessage = MutableStateFlow<String?>(null)
  val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

  private val _authInfoMessage = MutableStateFlow<String?>(null)
  val authInfoMessage: StateFlow<String?> = _authInfoMessage.asStateFlow()

  private val _statusMessage = MutableStateFlow<String?>(null)
  val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

  private val _firebaseUser = MutableStateFlow(firebaseAuthManager.currentUserSummary())
  val firebaseUser: StateFlow<FirebaseUserSummary?> = _firebaseUser.asStateFlow()

  private val _backendAuthStatus = MutableStateFlow(repository.currentBackendAuthStatus)
  val backendAuthStatus: StateFlow<SocialBackendAuthStatus> = _backendAuthStatus.asStateFlow()

  private val _sessionChecked = MutableStateFlow(false)
  private val _hasCompletedTutorial = MutableStateFlow(repository.hasCompletedTutorial())
  private val _skipTutorialForExistingSession = MutableStateFlow(false)
  private val _isReplayingTutorial = MutableStateFlow(false)
  val isReplayingTutorial: StateFlow<Boolean> = _isReplayingTutorial.asStateFlow()
  val isGoogleSignInConfigured: Boolean = repository.isGoogleSignInConfigured()

  val authGateState: StateFlow<AuthGateState> =
    combine(
      _sessionChecked,
      _firebaseUser,
      _uid,
      _hasCompletedTutorial,
      _skipTutorialForExistingSession,
      _isReplayingTutorial,
    ) { args ->
      val checked = args[0] as Boolean
      val fbUser = args[1] as FirebaseUserSummary?
      val currentUid = args[2] as String?
      val completed = args[3] as Boolean
      val skipExisting = args[4] as Boolean
      val replaying = args[5] as Boolean
      DandeAuthLogic.resolveGate(
        sessionChecked = checked,
        hasSession = fbUser != null || !currentUid.isNullOrBlank(),
        hasCompletedTutorial = completed,
        shouldSkipTutorialForExistingSession = skipExisting,
        isReplayingTutorial = replaying,
      )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AuthGateState.Checking)

  private val _soulmatesOptedIn = MutableStateFlow(repository.isSoulmatesOptedIn())
  val soulmatesOptedIn: StateFlow<Boolean> = _soulmatesOptedIn.asStateFlow()

  private val _soulmatesPendingDeletion = MutableStateFlow(repository.isSoulmatesPendingDeletion())
  val soulmatesPendingDeletion: StateFlow<Boolean> = _soulmatesPendingDeletion.asStateFlow()

  private val _soulmatesResult = MutableStateFlow<SoulmatesResult?>(null)
  val soulmatesResult: StateFlow<SoulmatesResult?> = _soulmatesResult.asStateFlow()

  private val _soulmatesStatus = MutableStateFlow<String?>(null)
  val soulmatesStatus: StateFlow<String?> = _soulmatesStatus.asStateFlow()

  private val _soulmatesLoading = MutableStateFlow(false)
  val soulmatesLoading: StateFlow<Boolean> = _soulmatesLoading.asStateFlow()

  private val _myTasteSnapshot = MutableStateFlow<MusicTasteSnapshot?>(null)
  val myTasteSnapshot: StateFlow<MusicTasteSnapshot?> = _myTasteSnapshot.asStateFlow()

  private val _friendTasteSnapshot = MutableStateFlow<MusicTasteSnapshot?>(null)
  val friendTasteSnapshot: StateFlow<MusicTasteSnapshot?> = _friendTasteSnapshot.asStateFlow()

  private val _togetherTotals = MutableStateFlow<Map<String, FriendshipTogetherTotal>>(emptyMap())
  val togetherTotals: StateFlow<Map<String, FriendshipTogetherTotal>> = _togetherTotals.asStateFlow()

  val totalBadgeCount: StateFlow<Int> =
    combine(_incomingRequests, _chats, _uid) { reqs, chatList, myUid ->
      val unread =
        if (myUid == null) 0
        else chatList.sumOf { it.unreadCount[myUid] ?: 0 }
      reqs.size + unread
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

  val hasActiveListeningFriend: StateFlow<Boolean> =
    combine(_friends) { (list) -> list.any { it.isActivelyListening } }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

  val incomingMessages: kotlinx.coroutines.flow.SharedFlow<IncomingDirectMessage> =
    repository.incomingMessages

  private var userObserversJob: Job? = null
  private var chatMessagesJob: Job? = null
  private var lastSyncedVideoId: String? = null
  private var lastSyncedPresenceKey: String? = null

  init {
    viewModelScope.launch {
      // 1. Primary: restore valid Firebase Auth session automatically (offline-safe).
      val existingFirebaseUser = firebaseAuthManager.currentUserSummary()
      if (existingFirebaseUser != null) {
        _firebaseUser.value = existingFirebaseUser
        if (!_hasCompletedTutorial.value) {
          _skipTutorialForExistingSession.value = true
          repository.setCompletedTutorial(true)
          _hasCompletedTutorial.value = true
        }
        val status = repository.syncFirebaseSessionWithSupabase()
        _backendAuthStatus.value = status
        if (status == SocialBackendAuthStatus.ConnectedFirebaseJwt) {
          repository.currentUid?.let { startObservingUser(it) }
        }
        _sessionChecked.value = true
        return@launch
      }

      // 2. Legacy transition fallback: preserve existing Supabase Auth sessions from v1.4.12.17.
      val hadPersisted = repository.hasPersistedSession()
      when (repository.restoreSession()) {
        SessionRestoreOutcome.Valid, SessionRestoreOutcome.ValidOfflineFallback -> {
          val restoredUid = repository.currentUid
          if (!restoredUid.isNullOrBlank()) {
            _backendAuthStatus.value = SocialBackendAuthStatus.ConnectedLegacySupabase
            if (hadPersisted && !_hasCompletedTutorial.value) {
              _skipTutorialForExistingSession.value = true
              repository.setCompletedTutorial(true)
              _hasCompletedTutorial.value = true
            }
            startObservingUser(restoredUid)
          } else {
            _uid.value = null
            _backendAuthStatus.value = SocialBackendAuthStatus.Unauthenticated
          }
        }
        SessionRestoreOutcome.Invalid, SessionRestoreOutcome.NoSession -> {
          _uid.value = null
          _backendAuthStatus.value = SocialBackendAuthStatus.Unauthenticated
        }
      }
      _sessionChecked.value = true
    }
  }

  private fun startObservingUser(uid: String) {
    _uid.value = uid
    userObserversJob?.cancel()
    userObserversJob =
      viewModelScope.launch {
        launch {
          repository.observeUser(uid).collect { user ->
            _currentUser.value = user
            _needsOnboarding.value = user == null || user.handle.isBlank()
          }
        }
        launch {
          repository.observeFriends(uid).collect { _friends.value = it }
        }
        launch {
          repository.observeIncomingRequests(uid).collect { _incomingRequests.value = it }
        }
        launch {
          repository.observeChats(uid).collect { _chats.value = it }
        }
        launch {
          repository.observeMusicStatuses().collect { result ->
            when (result) {
              is MusicStatusLoadResult.Success -> {
                _rawMusicStatuses.value = result.statuses
                _musicStatusesUnavailable.value = null
              }
              is MusicStatusLoadResult.Failure -> {
                when (result.error) {
                  is MusicStatusError.MissingTable -> {
                    _rawMusicStatuses.value = emptyMap()
                    _musicStatusesUnavailable.value = result.error.message
                  }
                  is MusicStatusError.Unauthorized -> {
                    _rawMusicStatuses.value = emptyMap()
                    _musicStatusesUnavailable.value = result.error.message
                  }
                  is MusicStatusError.Network -> {
                    // Preserve last known cached statuses when offline.
                  }
                  is MusicStatusError.Validation, is MusicStatusError.Unknown -> {
                    _musicStatusesUnavailable.value = result.error.message
                  }
                }
              }
            }
          }
        }
        launch {
          repository.observeFriendshipTogetherTotals().collect { result ->
            if (result is TogetherTotalsLoadResult.Loaded) {
              _togetherTotals.value = result.totalsByFriendUid
            }
          }
        }
        repository.setOnlineStatus(true)
      }
  }

  private suspend fun onFirebaseSignedIn(summary: FirebaseUserSummary) {
    _firebaseUser.value = summary
    _skipTutorialForExistingSession.value = false
    val status = repository.syncFirebaseSessionWithSupabase()
    _backendAuthStatus.value = status
    if (status == SocialBackendAuthStatus.ConnectedFirebaseJwt) {
      repository.currentUid?.let { startObservingUser(it) }
    }
  }

  fun signInWithEmail(email: String, password: String) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      _authInfoMessage.value = null
      firebaseAuthManager
        .signInWithEmail(email, password)
        .onSuccess { summary -> onFirebaseSignedIn(summary) }
        .onFailure { _errorMessage.value = it.message ?: "Sign-in failed" }
      _isLoading.value = false
    }
  }

  fun signUpWithEmail(email: String, password: String) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      _authInfoMessage.value = null
      firebaseAuthManager
        .signUpWithEmail(email, password)
        .onSuccess { summary ->
          onFirebaseSignedIn(summary)
          if (!summary.isEmailVerified) {
            _statusMessage.value =
              "Verification email sent to ${summary.email ?: email.trim()}."
          }
        }
        .onFailure { _errorMessage.value = it.message ?: "Account creation failed" }
      _isLoading.value = false
    }
  }

  fun sendPasswordResetEmail(email: String) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      _authInfoMessage.value = null
      firebaseAuthManager
        .sendPasswordResetEmail(email)
        .onSuccess {
          _authInfoMessage.value =
            "If an account exists for ${email.trim()}, a password reset link has been sent."
        }
        .onFailure { _errorMessage.value = it.message ?: "Could not send reset email." }
      _isLoading.value = false
    }
  }

  fun signInAnonymously() {
    // Anonymous guest access is intentionally disabled by Dande Music's mandatory auth policy.
    _errorMessage.value = "Sign in with Google or Email & Password to continue."
  }

  fun signInWithGoogle(idToken: String) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      _authInfoMessage.value = null
      firebaseAuthManager
        .signInWithGoogleIdToken(idToken)
        .onSuccess { summary -> onFirebaseSignedIn(summary) }
        .onFailure { _errorMessage.value = it.message ?: "Google sign-in failed" }
      _isLoading.value = false
    }
  }

  fun reportAuthError(message: String) {
    _errorMessage.value = message
  }

  fun clearAuthMessages() {
    _errorMessage.value = null
    _authInfoMessage.value = null
  }

  fun completeOnboardingTutorial() {
    repository.setCompletedTutorial(true)
    _hasCompletedTutorial.value = true
    _isReplayingTutorial.value = false
  }

  fun replayOnboardingTutorial() {
    _isReplayingTutorial.value = true
  }

  /**
   * Signs out of Firebase Auth and clears Supabase session tokens.
   * Never deletes local Room playlists, listening history, or downloaded offline audio files.
   */
  fun signOut() {
    userObserversJob?.cancel()
    chatMessagesJob?.cancel()
    repository.signOut()
    _firebaseUser.value = null
    _backendAuthStatus.value = SocialBackendAuthStatus.Unauthenticated
    _uid.value = null
    _currentUser.value = null
    _friends.value = emptyList()
    _incomingRequests.value = emptyList()
    _chats.value = emptyList()
    _messages.value = emptyList()
    _rawMusicStatuses.value = emptyMap()
    _soulmatesResult.value = null
    _friendTasteSnapshot.value = null
    _togetherTotals.value = emptyMap()
    _isReplayingTutorial.value = false
    _skipTutorialForExistingSession.value = false
    _errorMessage.value = null
    _authInfoMessage.value = null
    lastSyncedVideoId = null
    lastSyncedPresenceKey = null
  }

  fun completeOnboarding(handle: String, displayName: String, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      repository
        .createOrCompleteProfile(handle, displayName)
        .onSuccess {
          _currentUser.value = it
          _needsOnboarding.value = false
          _statusMessage.value = "Profile created as @${it.handle}"
          onDone()
        }
        .onFailure { _errorMessage.value = it.message ?: "Could not save profile" }
      _isLoading.value = false
    }
  }

  fun updateProfile(handle: String, displayName: String, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      _isLoading.value = true
      _errorMessage.value = null
      repository
        .updateProfile(handle, displayName)
        .onSuccess {
          _currentUser.value = it
          _statusMessage.value = "Updated profile to @${it.handle}"
          onDone()
        }
        .onFailure { _errorMessage.value = it.message ?: "Could not update profile" }
      _isLoading.value = false
    }
  }

  fun searchUsers(query: String) {
    viewModelScope.launch {
      if (normalizeHandle(query).isEmpty()) {
        _searchResults.value = emptyList()
        return@launch
      }
      _isSearching.value = true
      runCatching { repository.searchUsersByHandle(query) }
        .onSuccess { _searchResults.value = it }
        .onFailure { _errorMessage.value = it.message ?: "Search failed" }
      _isSearching.value = false
    }
  }

  fun sendFriendRequest(user: SocialUser) {
    viewModelScope.launch {
      repository
        .sendFriendRequest(user)
        .onSuccess { _statusMessage.value = "Request sent to @${user.handle}" }
        .onFailure { _errorMessage.value = it.message ?: "Could not send request" }
    }
  }

  fun acceptRequest(request: FriendRequest) {
    viewModelScope.launch {
      repository
        .acceptFriendRequest(request)
        .onSuccess { _statusMessage.value = "You are now friends with @${request.fromHandle}" }
        .onFailure { _errorMessage.value = it.message ?: "Could not accept request" }
    }
  }

  fun declineRequest(request: FriendRequest) {
    viewModelScope.launch {
      repository
        .declineFriendRequest(request.requestId)
        .onFailure { _errorMessage.value = it.message ?: "Could not decline request" }
    }
  }

  fun observeChatWith(friendUid: String) {
    val myUid = _uid.value ?: return
    val chatId = chatIdFor(myUid, friendUid)
    chatMessagesJob?.cancel()
    chatMessagesJob =
      viewModelScope.launch {
        repository.markChatRead(chatId)
        repository.observeMessages(chatId).collect { list ->
          _messages.value = list
        }
      }
  }

  fun markChatRead(friendUid: String) {
    val myUid = _uid.value ?: return
    viewModelScope.launch {
      repository.markChatRead(chatIdFor(myUid, friendUid))
    }
  }

  fun sendText(friendUid: String, text: String) {
    if (text.isBlank()) return
    viewModelScope.launch {
      repository
        .sendTextMessage(friendUid, text)
        .onFailure { _errorMessage.value = it.message ?: "Failed to send message" }
    }
  }

  fun sendRoomInvite(friendUid: String, roomCode: String, onSent: () -> Unit = {}) {
    val hostName = _currentUser.value?.displayName ?: "Dande Listener"
    viewModelScope.launch {
      repository
        .sendRoomInvite(friendUid, roomCode, hostName)
        .onSuccess {
          _statusMessage.value = "Room invite sent!"
          onSent()
        }
        .onFailure { _errorMessage.value = it.message ?: "Failed to send invite" }
    }
  }

  fun sendTrackShare(friendUid: String, track: SocialTrack) {
    viewModelScope.launch {
      repository
        .sendTrackShare(friendUid, track)
        .onSuccess { _statusMessage.value = "Shared ${track.title}" }
        .onFailure { _errorMessage.value = it.message ?: "Failed to share track" }
    }
  }

  fun sendTrackNote(
    friendUid: String,
    track: SocialTrack,
    note: String?,
    positionMs: Long?,
  ) {
    viewModelScope.launch {
      repository
        .sendTrackNote(friendUid, track, note, positionMs)
        .onFailure { _errorMessage.value = it.message ?: "Failed to share song note" }
    }
  }

  fun setMusicStatus(text: String, category: String?, emoji: String?) {
    viewModelScope.launch {
      repository
        .setMusicStatus(text, category, emoji)
        .onSuccess { saved ->
          _rawMusicStatuses.value = _rawMusicStatuses.value + (saved.userId to saved)
          _musicStatusesUnavailable.value = null
        }
        .onFailure { _errorMessage.value = it.message ?: "Could not update Music Status" }
    }
  }

  fun clearMusicStatus() {
    val myUid = _uid.value ?: return
    val previous = _rawMusicStatuses.value
    _rawMusicStatuses.value = previous - myUid
    viewModelScope.launch {
      repository
        .clearMusicStatus()
        .onFailure {
          _rawMusicStatuses.value = previous
          _errorMessage.value = it.message ?: "Could not clear Music Status"
        }
    }
  }

  fun syncCurrentTrack(track: SocialTrack?) {
    if (_uid.value == null || _needsOnboarding.value) return
    val newId = track?.videoId
    if (newId == lastSyncedVideoId) return
    lastSyncedVideoId = newId
    viewModelScope.launch {
      repository.updateCurrentTrack(track)
    }
  }

  fun syncPresence(
    isPlaying: Boolean,
    songTitle: String,
    artist: String,
    thumbnailUrl: String,
    videoId: String?,
    roomCode: String?,
  ) {
    if (_uid.value == null || _needsOnboarding.value) return
    val key = "$isPlaying|$videoId|$songTitle|$artist|$roomCode"
    if (key == lastSyncedPresenceKey) return
    lastSyncedPresenceKey = key
    viewModelScope.launch {
      repository.updatePresence(
        isPlaying = isPlaying,
        songTitle = songTitle,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        videoId = videoId,
        roomCode = roomCode,
      )
    }
  }

  fun heartbeatPresence() {
    if (_uid.value == null || _needsOnboarding.value) return
    viewModelScope.launch { repository.heartbeatPresence() }
  }

  fun markOffline() {
    if (_uid.value == null) return
    lastSyncedPresenceKey = null
    viewModelScope.launch { repository.markOffline() }
  }

  fun refreshSoulmates(friendUid: String, mySnapshot: MusicTasteSnapshot?) {
    viewModelScope.launch {
      _soulmatesLoading.value = true
      runCatching {
        val retryOutcome = repository.retrySoulmatesDeletionIfNeeded()
        if (retryOutcome is OptOutOutcome.RemoteDeleted) {
          _soulmatesPendingDeletion.value = false
          _soulmatesStatus.value = "Your taste snapshot has been deleted."
        } else if (retryOutcome is OptOutOutcome.LocalDisabledPendingDeletion) {
          _soulmatesPendingDeletion.value = true
          _soulmatesStatus.value = "Sharing paused locally — server deletion pending until you're back online."
        }

        if (!repository.isSoulmatesOptedIn() || repository.isSoulmatesPendingDeletion()) {
          _soulmatesResult.value = null
          _friendTasteSnapshot.value = null
          return@runCatching
        }

        if (mySnapshot != null) {
          _myTasteSnapshot.value = mySnapshot
          when (val up = repository.uploadTasteSnapshotIfAllowed(mySnapshot)) {
            is SnapshotUploadResult.MigrationMissing -> {
              _soulmatesStatus.value = "Music Soulmates backend table is not applied yet."
              _soulmatesResult.value = null
              return@runCatching
            }
            is SnapshotUploadResult.Error -> {
              _soulmatesStatus.value = "Could not sync taste summary right now."
            }
            else -> Unit
          }
        }

        when (val loaded = repository.fetchFriendTasteSnapshot(friendUid)) {
          is SnapshotLoadResult.Loaded -> {
            _friendTasteSnapshot.value = loaded.snapshot
            val mine = mySnapshot ?: _myTasteSnapshot.value
            if (mine != null) {
              _soulmatesResult.value = MusicSoulmatesCalculator.compute(mine, loaded.snapshot)
              _soulmatesStatus.value = null
            } else {
              _soulmatesResult.value = null
              _soulmatesStatus.value = "Play a few songs first to unlock your taste match."
            }
          }
          is SnapshotLoadResult.NotShared -> {
            _friendTasteSnapshot.value = null
            _soulmatesResult.value = null
            _soulmatesStatus.value = "Waiting for your friend to opt in to Music Soulmates."
          }
          is SnapshotLoadResult.MigrationMissing -> {
            _friendTasteSnapshot.value = null
            _soulmatesResult.value = null
            _soulmatesStatus.value = "Music Soulmates backend table is not applied yet."
          }
          is SnapshotLoadResult.Error -> {
            _friendTasteSnapshot.value = null
            _soulmatesResult.value = null
            _soulmatesStatus.value = "Taste match unavailable while offline."
          }
        }
      }.onFailure {
        _soulmatesResult.value = null
        _soulmatesStatus.value = "Taste match unavailable right now."
      }
      _soulmatesLoading.value = false
    }
  }

  fun setSoulmatesOptIn(
    enabled: Boolean,
    friendUid: String,
    mySnapshot: MusicTasteSnapshot?,
  ) {
    viewModelScope.launch {
      if (enabled) {
        repository.optInSoulmates()
        _soulmatesOptedIn.value = true
        _soulmatesPendingDeletion.value = false
        _soulmatesStatus.value = "Opted in — only a compact 30-day taste summary is shared."
        refreshSoulmates(friendUid, mySnapshot)
      } else {
        // Immediately reflect local opt-out before waiting on network DELETE.
        _soulmatesOptedIn.value = false
        _soulmatesResult.value = null
        _friendTasteSnapshot.value = null
        val outcome = runCatching { repository.optOutSoulmates() }.getOrElse {
          OptOutOutcome.LocalDisabledPendingDeletion(it.message ?: "Offline")
        }
        when (outcome) {
          is OptOutOutcome.RemoteDeleted -> {
            _soulmatesPendingDeletion.value = false
            _soulmatesStatus.value = "Your taste snapshot has been deleted."
          }
          is OptOutOutcome.LocalDisabledPendingDeletion -> {
            _soulmatesPendingDeletion.value = true
            _soulmatesStatus.value = "Sharing paused locally — server deletion pending until you're back online."
          }
        }
      }
    }
  }

  fun retrySoulmatesDeletion() {
    viewModelScope.launch {
      val outcome = runCatching { repository.retrySoulmatesDeletionIfNeeded() }.getOrNull()
      when (outcome) {
        is OptOutOutcome.RemoteDeleted -> {
          _soulmatesPendingDeletion.value = false
          _soulmatesStatus.value = "Your taste snapshot has been deleted."
        }
        is OptOutOutcome.LocalDisabledPendingDeletion -> {
          _soulmatesPendingDeletion.value = true
          _soulmatesStatus.value = "Still offline — deletion will retry automatically."
        }
        null -> Unit
      }
    }
  }

  fun deleteSocialData(onDeleted: () -> Unit = {}) {
    viewModelScope.launch {
      _isLoading.value = true
      repository
        .deleteMySocialData()
        .onSuccess {
          userObserversJob?.cancel()
          chatMessagesJob?.cancel()
          _firebaseUser.value = null
          _backendAuthStatus.value = SocialBackendAuthStatus.Unauthenticated
          _uid.value = null
          _currentUser.value = null
          _friends.value = emptyList()
          _incomingRequests.value = emptyList()
          _chats.value = emptyList()
          _messages.value = emptyList()
          _rawMusicStatuses.value = emptyMap()
          _soulmatesOptedIn.value = false
          _soulmatesPendingDeletion.value = false
          _soulmatesResult.value = null
          _friendTasteSnapshot.value = null
          _myTasteSnapshot.value = null
          _togetherTotals.value = emptyMap()
          _needsOnboarding.value = true
          _statusMessage.value = "Social data deleted from Dande Music."
          onDeleted()
        }
        .onFailure {
          _errorMessage.value = it.message ?: "Could not delete social data right now."
        }
      _isLoading.value = false
    }
  }

  fun retryBackendSync() {
    val fbUser = firebaseAuthManager.currentUserSummary() ?: return
    if (_backendAuthStatus.value == SocialBackendAuthStatus.ConnectedFirebaseJwt &&
      !_uid.value.isNullOrBlank()
    ) {
      return
    }
    viewModelScope.launch {
      _firebaseUser.value = fbUser
      val status = repository.syncFirebaseSessionWithSupabase()
      _backendAuthStatus.value = status
      if (status == SocialBackendAuthStatus.ConnectedFirebaseJwt) {
        repository.currentUid?.let { startObservingUser(it) }
      }
    }
  }

  fun handleRoomJoined(
    roomCode: String,
    onFriendsResolved: (String, Set<String>) -> Unit,
  ) {
    val normalized = RoomMembershipRepository.normalizeRoomCode(roomCode) ?: return
    if (_uid.value.isNullOrBlank()) return
    viewModelScope.launch {
      repository.upsertRoomMembership(normalized)
      val friendIds = _friends.value.mapTo(hashSetOf()) { it.friendUid }
      val result = repository.resolveAcceptedFriendsInRoom(normalized, friendIds)
      if (result is RoomFriendsResolveResult.Resolved && result.friendUids.isNotEmpty()) {
        onFriendsResolved(normalized, result.friendUids)
      }
    }
  }

  fun handleRoomMembersUpdated(
    roomCode: String,
    onFriendsResolved: (String, Set<String>) -> Unit,
  ) {
    val normalized = RoomMembershipRepository.normalizeRoomCode(roomCode) ?: return
    if (_uid.value.isNullOrBlank()) return
    viewModelScope.launch {
      val friendIds = _friends.value.mapTo(hashSetOf()) { it.friendUid }
      val result = repository.resolveAcceptedFriendsInRoom(normalized, friendIds)
      if (result is RoomFriendsResolveResult.Resolved && result.friendUids.isNotEmpty()) {
        onFriendsResolved(normalized, result.friendUids)
      }
    }
  }

  fun handleRoomLeft(roomCode: String) {
    val normalized = RoomMembershipRepository.normalizeRoomCode(roomCode) ?: return
    if (_uid.value.isNullOrBlank()) return
    viewModelScope.launch {
      repository.deleteRoomMembership(normalized)
    }
  }

  fun enqueueTogetherSegment(
    segmentId: String,
    friendUid: String,
    roomCode: String,
    endedAtEpochMs: Long,
    durationMs: Long,
  ) {
    viewModelScope.launch {
      runCatching {
        repository.enqueueTogetherSegment(
          segmentId = segmentId,
          friendUid = friendUid,
          roomCode = roomCode,
          endedAtEpochMs = endedAtEpochMs,
          durationMs = durationMs,
        )
        repository.flushPendingTogetherSegments()
      }
    }
  }

  fun clearError() {
    _errorMessage.value = null
  }

  fun clearStatus() {
    _statusMessage.value = null
  }

  override fun onCleared() {
    super.onCleared()
    userObserversJob?.cancel()
    chatMessagesJob?.cancel()
  }
}

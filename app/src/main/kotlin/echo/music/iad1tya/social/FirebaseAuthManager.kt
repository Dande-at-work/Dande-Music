package echo.music.iad1tya.social

import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

interface FirebaseTokenProvider {
  fun currentUserSummary(): FirebaseUserSummary?
  suspend fun getIdToken(forceRefresh: Boolean = false): String?
  fun signOut()
}

/**
 * Primary Firebase Authentication manager for Dande Music.
 *
 * Security invariants:
 * - Never allows anonymous guest access into the main app.
 * - Never automatically links accounts purely by matching email or phone number;
 *   explicit `linkWith*` methods require an already-authenticated session.
 * - Phone OTP is intentionally omitted here until Blaze billing, SMS quotas, and
 *   Play Integrity/SHA fingerprints are verified on the live Firebase project.
 */
@Singleton
class FirebaseAuthManager
@Inject
constructor() : FirebaseTokenProvider {

  private fun authOrNull(): FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()

  private fun FirebaseUser.toSummary(): FirebaseUserSummary =
    FirebaseUserSummary(
      uid = uid,
      email = email,
      displayName = displayName,
      photoUrl = photoUrl?.toString(),
      isEmailVerified = isEmailVerified,
      providerIds = providerData.mapNotNull { it.providerId }.filter { it != "firebase" }.toSet(),
    )

  override fun currentUserSummary(): FirebaseUserSummary? =
    authOrNull()?.currentUser?.toSummary()

  val isSignedIn: Boolean
    get() = authOrNull()?.currentUser != null

  val firebaseUid: String?
    get() = authOrNull()?.currentUser?.uid

  override suspend fun getIdToken(forceRefresh: Boolean): String? =
    withContext(Dispatchers.IO) {
      val user = authOrNull()?.currentUser ?: return@withContext null
      suspendCancellableCoroutine { cont ->
        user
          .getIdToken(forceRefresh)
          .addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result.token)
          }
          .addOnFailureListener {
            if (cont.isActive) cont.resume(null)
          }
      }
    }

  suspend fun signInWithGoogleIdToken(idToken: String): Result<FirebaseUserSummary> =
    withContext(Dispatchers.IO) {
      val auth = authOrNull()
        ?: return@withContext Result.failure(IllegalStateException("Firebase Auth is unavailable."))
      val credential = GoogleAuthProvider.getCredential(idToken, null)
      suspendCancellableCoroutine { cont ->
        auth
          .signInWithCredential(credential)
          .addOnSuccessListener { res ->
            val user = res.user
            if (user != null) {
              if (cont.isActive) cont.resume(Result.success(user.toSummary()))
            } else {
              if (cont.isActive) cont.resume(Result.failure(IllegalStateException("Missing Firebase user.")))
            }
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun signInWithEmail(rawEmail: String, password: String): Result<FirebaseUserSummary> =
    withContext(Dispatchers.IO) {
      val auth = authOrNull()
        ?: return@withContext Result.failure(IllegalStateException("Firebase Auth is unavailable."))
      suspendCancellableCoroutine { cont ->
        auth
          .signInWithEmailAndPassword(rawEmail.trim(), password)
          .addOnSuccessListener { res ->
            val user = res.user
            if (user != null) {
              if (cont.isActive) cont.resume(Result.success(user.toSummary()))
            } else {
              if (cont.isActive) cont.resume(Result.failure(IllegalStateException("Missing Firebase user.")))
            }
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun signUpWithEmail(rawEmail: String, password: String): Result<FirebaseUserSummary> =
    withContext(Dispatchers.IO) {
      val auth = authOrNull()
        ?: return@withContext Result.failure(IllegalStateException("Firebase Auth is unavailable."))
      suspendCancellableCoroutine { cont ->
        auth
          .createUserWithEmailAndPassword(rawEmail.trim(), password)
          .addOnSuccessListener { res ->
            val user = res.user
            if (user != null) {
              // Best-effort email verification dispatch (does not fail account creation).
              runCatching { user.sendEmailVerification() }
              if (cont.isActive) cont.resume(Result.success(user.toSummary()))
            } else {
              if (cont.isActive) cont.resume(Result.failure(IllegalStateException("Missing Firebase user.")))
            }
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun sendPasswordResetEmail(rawEmail: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      val auth = authOrNull()
        ?: return@withContext Result.failure(IllegalStateException("Firebase Auth is unavailable."))
      suspendCancellableCoroutine { cont ->
        auth
          .sendPasswordResetEmail(rawEmail.trim())
          .addOnSuccessListener {
            if (cont.isActive) cont.resume(Result.success(Unit))
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun resendVerificationEmail(): Result<Unit> =
    withContext(Dispatchers.IO) {
      val user = authOrNull()?.currentUser
        ?: return@withContext Result.failure(IllegalStateException("Not signed in."))
      suspendCancellableCoroutine { cont ->
        user
          .sendEmailVerification()
          .addOnSuccessListener {
            if (cont.isActive) cont.resume(Result.success(Unit))
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun linkWithGoogleIdToken(idToken: String): Result<FirebaseUserSummary> =
    withContext(Dispatchers.IO) {
      val user = authOrNull()?.currentUser
        ?: return@withContext Result.failure(IllegalStateException("Sign in first before linking Google."))
      val credential = GoogleAuthProvider.getCredential(idToken, null)
      suspendCancellableCoroutine { cont ->
        user
          .linkWithCredential(credential)
          .addOnSuccessListener { res ->
            val linked = res.user ?: user
            if (cont.isActive) cont.resume(Result.success(linked.toSummary()))
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  suspend fun linkWithEmailPassword(rawEmail: String, password: String): Result<FirebaseUserSummary> =
    withContext(Dispatchers.IO) {
      val user = authOrNull()?.currentUser
        ?: return@withContext Result.failure(IllegalStateException("Sign in first before linking Email."))
      val credential = EmailAuthProvider.getCredential(rawEmail.trim(), password)
      suspendCancellableCoroutine { cont ->
        user
          .linkWithCredential(credential)
          .addOnSuccessListener { res ->
            val linked = res.user ?: user
            if (cont.isActive) cont.resume(Result.success(linked.toSummary()))
          }
          .addOnFailureListener { e ->
            if (cont.isActive) cont.resume(Result.failure(wrapFirebaseException(e)))
          }
      }
    }

  override fun signOut() {
    runCatching { authOrNull()?.signOut() }
  }

  private fun wrapFirebaseException(e: Exception): IllegalStateException {
    val errorCode = (e as? FirebaseAuthException)?.errorCode
    val (_, userMessage) =
      FirebaseAuthLogic.mapError(
        errorCode = errorCode,
        exceptionSimpleName = e::class.java.simpleName,
        rawMessage = e.message,
      )
    return IllegalStateException(userMessage, e)
  }
}

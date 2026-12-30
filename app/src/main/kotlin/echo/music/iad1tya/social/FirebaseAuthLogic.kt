package echo.music.iad1tya.social

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

const val DANDE_FIREBASE_PROJECT_ID = "dande-music"
const val DANDE_FIREBASE_ISSUER = "https://securetoken.google.com/$DANDE_FIREBASE_PROJECT_ID"

data class FirebaseUserSummary(
  val uid: String,
  val email: String?,
  val displayName: String?,
  val photoUrl: String?,
  val isEmailVerified: Boolean,
  val providerIds: Set<String> = emptySet(),
)

enum class SocialBackendAuthStatus {
  Unauthenticated,
  ConnectedFirebaseJwt,
  ConnectedLegacySupabase,
  FirebaseJwtMissingRoleClaim,
  FirebaseJwtPendingThirdPartyConfig,
}

data class FirebaseJwtClaimCheck(
  val issuer: String?,
  val audience: String?,
  val subject: String?,
  val roleClaim: String?,
  val expiresAtEpochSec: Long?,
  val isIssuerValid: Boolean,
  val isAudienceValid: Boolean,
  val hasAuthenticatedRoleClaim: Boolean,
  val isExpired: Boolean,
) {
  val isReadyForSupabaseThirdPartyAuth: Boolean
    get() =
      isIssuerValid &&
        isAudienceValid &&
        !subject.isNullOrBlank() &&
        hasAuthenticatedRoleClaim &&
        !isExpired
}

enum class FirebaseAuthErrorKind {
  Cancelled,
  AccountCollision,
  InvalidCredentials,
  UserNotFound,
  EmailAlreadyInUse,
  WeakPassword,
  TokenExpired,
  Network,
  TooManyRequests,
  ProviderDisabled,
  Unknown,
}

object FirebaseAuthLogic {
  private val json = Json { ignoreUnknownKeys = true }

  /**
   * Client-side inspection of a Firebase ID token payload for diagnostics ONLY.
   *
   * SECURITY INVARIANT: This does NOT verify the JWT signature. Supabase PostgREST/Realtime
   * strictly verifies signatures, issuer, audience, expiry, and Postgres role claims server-side.
   */
  fun inspectJwtClaims(
    jwt: String,
    expectedIssuer: String = DANDE_FIREBASE_ISSUER,
    expectedAudience: String = DANDE_FIREBASE_PROJECT_ID,
    nowEpochSec: Long = System.currentTimeMillis() / 1000L,
  ): FirebaseJwtClaimCheck? {
    val parts = jwt.split(".")
    if (parts.size != 3) return null
    val payloadBytes =
      runCatching { Base64.getUrlDecoder().decode(parts[1]) }.getOrNull() ?: return null
    val obj =
      runCatching { json.parseToJsonElement(payloadBytes.decodeToString()).jsonObject }.getOrNull()
        ?: return null
    val iss = obj["iss"]?.jsonPrimitive?.contentOrNull
    val aud = obj["aud"]?.jsonPrimitive?.contentOrNull
    val sub = obj["sub"]?.jsonPrimitive?.contentOrNull
    val role = obj["role"]?.jsonPrimitive?.contentOrNull
    val exp = obj["exp"]?.jsonPrimitive?.longOrNull
    return FirebaseJwtClaimCheck(
      issuer = iss,
      audience = aud,
      subject = sub,
      roleClaim = role,
      expiresAtEpochSec = exp,
      isIssuerValid = iss == expectedIssuer,
      isAudienceValid = aud == expectedAudience,
      hasAuthenticatedRoleClaim = role == "authenticated",
      isExpired = exp != null && exp <= nowEpochSec,
    )
  }

  fun mapError(
    errorCode: String?,
    exceptionSimpleName: String?,
    rawMessage: String?,
  ): Pair<FirebaseAuthErrorKind, String> {
    val code = errorCode.orEmpty().uppercase()
    val name = exceptionSimpleName.orEmpty().lowercase()
    val msg = rawMessage.orEmpty().lowercase()
    val kind =
      when {
        name.contains("cancel") || msg.contains("cancel") -> FirebaseAuthErrorKind.Cancelled
        code == "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" ||
          name.contains("usercollision") ||
          msg.contains("different credential") -> FirebaseAuthErrorKind.AccountCollision
        code == "ERROR_EMAIL_ALREADY_IN_USE" || msg.contains("already in use") ->
          FirebaseAuthErrorKind.EmailAlreadyInUse
        code == "ERROR_WEAK_PASSWORD" || name.contains("weakpassword") ->
          FirebaseAuthErrorKind.WeakPassword
        code == "ERROR_USER_TOKEN_EXPIRED" || code == "ERROR_INVALID_USER_TOKEN" ->
          FirebaseAuthErrorKind.TokenExpired
        code == "ERROR_USER_NOT_FOUND" || name.contains("invaliduser") ->
          FirebaseAuthErrorKind.UserNotFound
        code == "ERROR_WRONG_PASSWORD" ||
          code == "ERROR_INVALID_CREDENTIAL" ||
          code == "ERROR_INVALID_EMAIL" ||
          name.contains("invalidcredentials") -> FirebaseAuthErrorKind.InvalidCredentials
        code == "ERROR_TOO_MANY_REQUESTS" || msg.contains("too many requests") ->
          FirebaseAuthErrorKind.TooManyRequests
        code == "ERROR_OPERATION_NOT_ALLOWED" || msg.contains("not allowed") || msg.contains("disabled") ->
          FirebaseAuthErrorKind.ProviderDisabled
        name.contains("network") || msg.contains("network") || msg.contains("timeout") ->
          FirebaseAuthErrorKind.Network
        else -> FirebaseAuthErrorKind.Unknown
      }
    val userMessage =
      when (kind) {
        FirebaseAuthErrorKind.Cancelled -> "Sign-in was cancelled."
        FirebaseAuthErrorKind.AccountCollision ->
          "An account already exists with this email under another sign-in method. Sign in with your original method first — automatic email linking is disabled for security."
        FirebaseAuthErrorKind.EmailAlreadyInUse ->
          "An account with this email already exists. Switch to Sign In."
        FirebaseAuthErrorKind.WeakPassword ->
          "Password must be at least 6 characters."
        FirebaseAuthErrorKind.TokenExpired ->
          "Your session expired. Please sign in again."
        FirebaseAuthErrorKind.UserNotFound ->
          "No account found for this email address."
        FirebaseAuthErrorKind.InvalidCredentials ->
          "Incorrect email, password, or expired sign-in credential."
        FirebaseAuthErrorKind.TooManyRequests ->
          "Too many attempts. Please wait a moment and try again."
        FirebaseAuthErrorKind.ProviderDisabled ->
          "This sign-in method is not enabled in Firebase Authentication yet."
        FirebaseAuthErrorKind.Network ->
          "Network error. Check your internet connection and try again."
        FirebaseAuthErrorKind.Unknown ->
          rawMessage?.takeIf { it.isNotBlank() } ?: "Authentication failed. Please try again."
      }
    return kind to userMessage
  }

  fun resolveBackendAuthStatus(
    hasFirebaseUser: Boolean,
    firebaseJwtCheck: FirebaseJwtClaimCheck?,
    supabaseAcceptedFirebaseJwt: Boolean,
    hasLegacySupabaseSession: Boolean,
  ): SocialBackendAuthStatus =
    when {
      hasFirebaseUser && supabaseAcceptedFirebaseJwt -> SocialBackendAuthStatus.ConnectedFirebaseJwt
      hasFirebaseUser && firebaseJwtCheck != null && !firebaseJwtCheck.hasAuthenticatedRoleClaim ->
        SocialBackendAuthStatus.FirebaseJwtMissingRoleClaim
      hasFirebaseUser -> SocialBackendAuthStatus.FirebaseJwtPendingThirdPartyConfig
      hasLegacySupabaseSession -> SocialBackendAuthStatus.ConnectedLegacySupabase
      else -> SocialBackendAuthStatus.Unauthenticated
    }

  /**
   * Prevents leaking a cached Supabase `profile_id` UUID from a previous Firebase user
   * after an account switch or offline restart.
   */
  fun resolveEffectiveProfileId(
    activeFirebaseUid: String?,
    cachedFirebaseUid: String?,
    cachedMappedProfileUuid: String?,
    legacySupabaseUserId: String?,
  ): String? {
    val fb = activeFirebaseUid?.takeIf { it.isNotBlank() }
    if (fb != null) {
      return if (cachedFirebaseUid == fb) {
        cachedMappedProfileUuid?.takeIf { it.isNotBlank() }
      } else {
        null
      }
    }
    return legacySupabaseUserId?.takeIf { it.isNotBlank() }
  }
}

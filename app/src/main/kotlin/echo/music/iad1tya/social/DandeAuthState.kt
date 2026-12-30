package echo.music.iad1tya.social

import android.content.Context
import android.content.SharedPreferences

enum class AuthGateState {
  Checking,
  Unauthenticated,
  Onboarding,
  Ready,
}

enum class AuthErrorKind {
  GoogleNotConfigured,
  InvalidCredentials,
  EmailAlreadyInUse,
  WeakPassword,
  EmailNotConfirmed,
  Network,
  Unknown,
}

sealed interface EmailSignUpOutcome {
  data class SignedIn(val uid: String) : EmailSignUpOutcome
  data class ConfirmationRequired(val email: String) : EmailSignUpOutcome
}

sealed interface SessionRestoreOutcome {
  data object Valid : SessionRestoreOutcome
  data object ValidOfflineFallback : SessionRestoreOutcome
  data object Invalid : SessionRestoreOutcome
  data object NoSession : SessionRestoreOutcome
}

interface OnboardingPrefsStore {
  fun hasCompletedTutorial(): Boolean
  fun setCompletedTutorial(completed: Boolean)
}

class SharedPreferencesOnboardingPrefsStore(
  context: Context,
  prefsName: String = PREFS_NAME,
) : OnboardingPrefsStore {
  private val prefs: SharedPreferences =
    context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

  override fun hasCompletedTutorial(): Boolean =
    prefs.getBoolean(KEY_COMPLETED_TUTORIAL, false)

  override fun setCompletedTutorial(completed: Boolean) {
    prefs.edit().putBoolean(KEY_COMPLETED_TUTORIAL, completed).apply()
  }

  companion object {
    const val PREFS_NAME = "dande_onboarding_prefs"
    private const val KEY_COMPLETED_TUTORIAL = "has_completed_tutorial_v1"
  }
}

object DandeAuthLogic {
  private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

  fun isValidEmail(raw: String): Boolean = EMAIL_REGEX.matches(raw.trim())

  fun isValidPassword(raw: String): Boolean = raw.length >= 6

  fun resolveGate(
    sessionChecked: Boolean,
    hasSession: Boolean,
    hasCompletedTutorial: Boolean,
    shouldSkipTutorialForExistingSession: Boolean,
    isReplayingTutorial: Boolean = false,
  ): AuthGateState =
    when {
      !sessionChecked -> AuthGateState.Checking
      !hasSession -> AuthGateState.Unauthenticated
      isReplayingTutorial -> AuthGateState.Onboarding
      !hasCompletedTutorial && !shouldSkipTutorialForExistingSession -> AuthGateState.Onboarding
      else -> AuthGateState.Ready
    }

  fun classifyAuthError(httpCode: Int, rawBody: String): AuthErrorKind {
    val lower = rawBody.lowercase()
    return when {
      lower.contains("email not confirmed") -> AuthErrorKind.EmailNotConfirmed
      lower.contains("invalid login credentials") || lower.contains("invalid_credentials") ->
        AuthErrorKind.InvalidCredentials
      lower.contains("already registered") || lower.contains("user already exists") ->
        AuthErrorKind.EmailAlreadyInUse
      lower.contains("password should be at least") || lower.contains("weak_password") ->
        AuthErrorKind.WeakPassword
      lower.contains("provider is not enabled") -> AuthErrorKind.GoogleNotConfigured
      httpCode == 0 || httpCode >= 500 -> AuthErrorKind.Network
      else -> AuthErrorKind.Unknown
    }
  }

  fun userFacingAuthError(kind: AuthErrorKind, fallback: String): String =
    when (kind) {
      AuthErrorKind.GoogleNotConfigured ->
        "Google Sign-In is not enabled on the server yet. Please use Email & Password below."
      AuthErrorKind.InvalidCredentials ->
        "Incorrect email or password. Please try again."
      AuthErrorKind.EmailAlreadyInUse ->
        "An account with this email already exists. Switch to Sign In."
      AuthErrorKind.WeakPassword ->
        "Password must be at least 6 characters."
      AuthErrorKind.EmailNotConfirmed ->
        "Please verify your email address using the link we sent before signing in."
      AuthErrorKind.Network ->
        "Couldn't reach Dande Music servers. Check your internet connection and retry."
      AuthErrorKind.Unknown ->
        fallback.ifBlank { "Sign-in failed. Please try again." }
    }
}

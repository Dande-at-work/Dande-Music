package echo.music.iad1tya.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DandeAuthStateTest {

  @Test
  fun resolveGateFollowsMandatoryAuthAndOnboardingFlow() {
    // Checking state
    assertEquals(
      AuthGateState.Checking,
      DandeAuthLogic.resolveGate(
        sessionChecked = false,
        hasSession = false,
        hasCompletedTutorial = false,
        shouldSkipTutorialForExistingSession = false,
      ),
    )
    // Unauthenticated always routes to Auth (no guest bypass)
    assertEquals(
      AuthGateState.Unauthenticated,
      DandeAuthLogic.resolveGate(
        sessionChecked = true,
        hasSession = false,
        hasCompletedTutorial = true,
        shouldSkipTutorialForExistingSession = false,
      ),
    )
    // Fresh sign-in shows onboarding once
    assertEquals(
      AuthGateState.Onboarding,
      DandeAuthLogic.resolveGate(
        sessionChecked = true,
        hasSession = true,
        hasCompletedTutorial = false,
        shouldSkipTutorialForExistingSession = false,
      ),
    )
    // Returning authenticated user from previous version skips onboarding
    assertEquals(
      AuthGateState.Ready,
      DandeAuthLogic.resolveGate(
        sessionChecked = true,
        hasSession = true,
        hasCompletedTutorial = false,
        shouldSkipTutorialForExistingSession = true,
      ),
    )
    // Replay tutorial overrides Ready state while authenticated
    assertEquals(
      AuthGateState.Onboarding,
      DandeAuthLogic.resolveGate(
        sessionChecked = true,
        hasSession = true,
        hasCompletedTutorial = true,
        shouldSkipTutorialForExistingSession = true,
        isReplayingTutorial = true,
      ),
    )
    // Logout forces Unauthenticated even if replay was toggled
    assertEquals(
      AuthGateState.Unauthenticated,
      DandeAuthLogic.resolveGate(
        sessionChecked = true,
        hasSession = false,
        hasCompletedTutorial = true,
        shouldSkipTutorialForExistingSession = false,
        isReplayingTutorial = true,
      ),
    )
  }

  @Test
  fun emailAndPasswordValidationWorks() {
    assertTrue(DandeAuthLogic.isValidEmail("listener@dande.music"))
    assertFalse(DandeAuthLogic.isValidEmail("not-an-email"))
    assertFalse(DandeAuthLogic.isValidEmail(""))
    assertTrue(DandeAuthLogic.isValidPassword("123456"))
    assertFalse(DandeAuthLogic.isValidPassword("12345"))
  }

  @Test
  fun classifiesSupabaseAuthErrorsAccurately() {
    assertEquals(
      AuthErrorKind.InvalidCredentials,
      DandeAuthLogic.classifyAuthError(400, """{"msg":"Invalid login credentials"}"""),
    )
    assertEquals(
      AuthErrorKind.EmailAlreadyInUse,
      DandeAuthLogic.classifyAuthError(422, """{"msg":"User already registered"}"""),
    )
    assertEquals(
      AuthErrorKind.EmailNotConfirmed,
      DandeAuthLogic.classifyAuthError(400, """{"msg":"Email not confirmed"}"""),
    )
    assertEquals(
      AuthErrorKind.GoogleNotConfigured,
      DandeAuthLogic.classifyAuthError(400, """{"msg":"Unsupported provider: provider is not enabled"}"""),
    )
    assertEquals(
      AuthErrorKind.Network,
      DandeAuthLogic.classifyAuthError(503, "Service unavailable"),
    )
  }
}

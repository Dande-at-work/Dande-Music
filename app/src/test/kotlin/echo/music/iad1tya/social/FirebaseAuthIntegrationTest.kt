package echo.music.iad1tya.social

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseAuthIntegrationTest {

  private fun fakeJwt(payloadJson: String): String {
    val enc = Base64.getUrlEncoder().withoutPadding()
    val header = enc.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
    val payload = enc.encodeToString(payloadJson.toByteArray())
    return "$header.$payload.sig"
  }

  @Test
  fun jwtClaimCheckValidatesIssuerAudienceRoleAndExpiry() {
    val valid =
      fakeJwt(
        """{"iss":"https://securetoken.google.com/dande-music","aud":"dande-music","sub":"fbUid12345","role":"authenticated","exp":2000000000}""",
      )
    val checkValid = FirebaseAuthLogic.inspectJwtClaims(valid, nowEpochSec = 1_800_000_000L)
    assertNotNull(checkValid)
    assertTrue(checkValid!!.isReadyForSupabaseThirdPartyAuth)
    assertTrue(checkValid.isIssuerValid)
    assertTrue(checkValid.isAudienceValid)
    assertTrue(checkValid.hasAuthenticatedRoleClaim)
    assertFalse(checkValid.isExpired)

    val wrongAud =
      fakeJwt(
        """{"iss":"https://securetoken.google.com/dande-music","aud":"other-project","sub":"fbUid12345","role":"authenticated","exp":2000000000}""",
      )
    val checkWrongAud = FirebaseAuthLogic.inspectJwtClaims(wrongAud, nowEpochSec = 1_800_000_000L)
    assertNotNull(checkWrongAud)
    assertFalse(checkWrongAud!!.isAudienceValid)
    assertFalse(checkWrongAud.isReadyForSupabaseThirdPartyAuth)

    val missingRole =
      fakeJwt(
        """{"iss":"https://securetoken.google.com/dande-music","aud":"dande-music","sub":"fbUid12345","exp":2000000000}""",
      )
    val checkNoRole = FirebaseAuthLogic.inspectJwtClaims(missingRole, nowEpochSec = 1_800_000_000L)
    assertNotNull(checkNoRole)
    assertFalse(checkNoRole!!.hasAuthenticatedRoleClaim)
    assertFalse(checkNoRole.isReadyForSupabaseThirdPartyAuth)

    val wrongIssuer =
      fakeJwt(
        """{"iss":"https://securetoken.google.com/other-project","aud":"dande-music","sub":"fbUid12345","role":"authenticated","exp":2000000000}""",
      )
    val checkWrongIss = FirebaseAuthLogic.inspectJwtClaims(wrongIssuer, nowEpochSec = 1_800_000_000L)
    assertNotNull(checkWrongIss)
    assertFalse(checkWrongIss!!.isIssuerValid)
    assertFalse(checkWrongIss.isReadyForSupabaseThirdPartyAuth)

    val expired =
      fakeJwt(
        """{"iss":"https://securetoken.google.com/dande-music","aud":"dande-music","sub":"fbUid12345","role":"authenticated","exp":1700000000}""",
      )
    val checkExp = FirebaseAuthLogic.inspectJwtClaims(expired, nowEpochSec = 1_800_000_000L)
    assertNotNull(checkExp)
    assertTrue(checkExp!!.isExpired)
    assertFalse(checkExp.isReadyForSupabaseThirdPartyAuth)

    assertNull(FirebaseAuthLogic.inspectJwtClaims("not-a-jwt"))
  }

  @Test
  fun mapsFirebaseErrorCodesAndNeverAutoLinksOnCollision() {
    val (collisionKind, collisionMsg) =
      FirebaseAuthLogic.mapError(
        errorCode = "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL",
        exceptionSimpleName = "FirebaseAuthUserCollisionException",
        rawMessage = "An account already exists",
      )
    assertEquals(FirebaseAuthErrorKind.AccountCollision, collisionKind)
    assertTrue(collisionMsg.contains("automatic email linking is disabled"))

    assertEquals(
      FirebaseAuthErrorKind.TokenExpired,
      FirebaseAuthLogic.mapError("ERROR_USER_TOKEN_EXPIRED", null, null).first,
    )
    assertEquals(
      FirebaseAuthErrorKind.InvalidCredentials,
      FirebaseAuthLogic.mapError("ERROR_WRONG_PASSWORD", null, null).first,
    )
    assertEquals(
      FirebaseAuthErrorKind.WeakPassword,
      FirebaseAuthLogic.mapError("ERROR_WEAK_PASSWORD", null, null).first,
    )
    assertEquals(
      FirebaseAuthErrorKind.ProviderDisabled,
      FirebaseAuthLogic.mapError("ERROR_OPERATION_NOT_ALLOWED", null, null).first,
    )
    assertEquals(
      FirebaseAuthErrorKind.TooManyRequests,
      FirebaseAuthLogic.mapError("ERROR_TOO_MANY_REQUESTS", null, null).first,
    )
    assertEquals(
      FirebaseAuthErrorKind.Network,
      FirebaseAuthLogic.mapError(null, "FirebaseNetworkException", "network error").first,
    )
    assertEquals(
      FirebaseAuthErrorKind.Cancelled,
      FirebaseAuthLogic.mapError(null, "CancellationException", "cancelled").first,
    )
  }

  @Test
  fun resolvesBackendAuthStatusAccurately() {
    val noRole =
      FirebaseJwtClaimCheck(
        issuer = DANDE_FIREBASE_ISSUER,
        audience = DANDE_FIREBASE_PROJECT_ID,
        subject = "fb123",
        roleClaim = null,
        expiresAtEpochSec = 2_000_000_000L,
        isIssuerValid = true,
        isAudienceValid = true,
        hasAuthenticatedRoleClaim = false,
        isExpired = false,
      )
    assertEquals(
      SocialBackendAuthStatus.FirebaseJwtMissingRoleClaim,
      FirebaseAuthLogic.resolveBackendAuthStatus(
        hasFirebaseUser = true,
        firebaseJwtCheck = noRole,
        supabaseAcceptedFirebaseJwt = false,
        hasLegacySupabaseSession = false,
      ),
    )

    val withRole = noRole.copy(roleClaim = "authenticated", hasAuthenticatedRoleClaim = true)
    assertEquals(
      SocialBackendAuthStatus.FirebaseJwtPendingThirdPartyConfig,
      FirebaseAuthLogic.resolveBackendAuthStatus(
        hasFirebaseUser = true,
        firebaseJwtCheck = withRole,
        supabaseAcceptedFirebaseJwt = false,
        hasLegacySupabaseSession = false,
      ),
    )

    assertEquals(
      SocialBackendAuthStatus.ConnectedFirebaseJwt,
      FirebaseAuthLogic.resolveBackendAuthStatus(
        hasFirebaseUser = true,
        firebaseJwtCheck = withRole,
        supabaseAcceptedFirebaseJwt = true,
        hasLegacySupabaseSession = false,
      ),
    )

    assertEquals(
      SocialBackendAuthStatus.ConnectedLegacySupabase,
      FirebaseAuthLogic.resolveBackendAuthStatus(
        hasFirebaseUser = false,
        firebaseJwtCheck = null,
        supabaseAcceptedFirebaseJwt = false,
        hasLegacySupabaseSession = true,
      ),
    )

    assertEquals(
      SocialBackendAuthStatus.Unauthenticated,
      FirebaseAuthLogic.resolveBackendAuthStatus(
        hasFirebaseUser = false,
        firebaseJwtCheck = null,
        supabaseAcceptedFirebaseJwt = false,
        hasLegacySupabaseSession = false,
      ),
    )
  }

  @Test
  fun resolveEffectiveProfileIdPreventsCrossAccountLeak() {
    // Matching Firebase UID returns its cached mapped Supabase UUID
    assertEquals(
      "uuid-a",
      FirebaseAuthLogic.resolveEffectiveProfileId(
        activeFirebaseUid = "fb-a",
        cachedFirebaseUid = "fb-a",
        cachedMappedProfileUuid = "uuid-a",
        legacySupabaseUserId = "legacy-uuid",
      ),
    )
    // Different Firebase UID NEVER inherits previous user's cached UUID or legacy UUID
    assertNull(
      FirebaseAuthLogic.resolveEffectiveProfileId(
        activeFirebaseUid = "fb-b",
        cachedFirebaseUid = "fb-a",
        cachedMappedProfileUuid = "uuid-a",
        legacySupabaseUserId = "legacy-uuid",
      ),
    )
    // No Firebase user falls back cleanly to legacy Supabase Auth session UUID
    assertEquals(
      "legacy-uuid",
      FirebaseAuthLogic.resolveEffectiveProfileId(
        activeFirebaseUid = null,
        cachedFirebaseUid = "fb-a",
        cachedMappedProfileUuid = "uuid-a",
        legacySupabaseUserId = "legacy-uuid",
      ),
    )
  }
}

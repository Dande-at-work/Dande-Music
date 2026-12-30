package echo.music.iad1tya.social

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.GetSignInIntentRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import echo.music.iad1tya.BuildConfig

@Composable
fun rememberGoogleSignInLauncher(
  onIdToken: (String) -> Unit,
  onError: (String) -> Unit,
): () -> Unit {
  val context = LocalContext.current
  val signInClient = Identity.getSignInClient(context)

  val launcher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
      if (result.resultCode != Activity.RESULT_OK) {
        onError("Google sign-in was cancelled.")
        return@rememberLauncherForActivityResult
      }
      try {
        val credential = signInClient.getSignInCredentialFromIntent(result.data)
        val idToken = credential.googleIdToken
        if (!idToken.isNullOrBlank()) {
          onIdToken(idToken)
        } else {
          onError(
            "Google Sign-In did not return an ID token. Verify GOOGLE_WEB_CLIENT_ID matches your Supabase Google provider.",
          )
        }
      } catch (e: ApiException) {
        onError(
          "Google Sign-In failed (code ${e.statusCode}). Verify OAuth SHA fingerprints and client ID configuration.",
        )
      }
    }

  return {
    val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
    if (webClientId.isEmpty()) {
      onError(
        "Google Sign-In is not configured for this build yet (GOOGLE_WEB_CLIENT_ID missing). Use Email & Password below.",
      )
    } else {
      val request =
        GetSignInIntentRequest.builder()
          .setServerClientId(webClientId)
          .build()
      signInClient
        .getSignInIntent(request)
        .addOnSuccessListener { pendingIntent ->
          try {
            launcher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
          } catch (e: Exception) {
            onError("Could not launch Google Sign-In: ${e.message ?: "Unknown error"}")
          }
        }
        .addOnFailureListener { e ->
          onError(
            "Google Sign-In unavailable: ${e.message ?: "Verify Google Play Services and OAuth configuration."}",
          )
        }
    }
  }
}

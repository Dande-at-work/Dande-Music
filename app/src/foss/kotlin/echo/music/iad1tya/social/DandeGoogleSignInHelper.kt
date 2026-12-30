package echo.music.iad1tya.social

import androidx.compose.runtime.Composable

@Composable
fun rememberGoogleSignInLauncher(
  onIdToken: (String) -> Unit,
  onError: (String) -> Unit,
): () -> Unit = {
  onError("Google Sign-In requires Google Play Services (GMS build). Use Email & Password below.")
}

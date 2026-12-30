package echo.music.iad1tya.ui.screens.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import echo.music.iad1tya.R
import echo.music.iad1tya.social.DandeAuthLogic
import echo.music.iad1tya.social.rememberGoogleSignInLauncher
import echo.music.iad1tya.ui.theme.NothingFonts
import echo.music.iad1tya.ui.theme.NothingRed
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing

/**
 * Mandatory Nothing OS-inspired authentication screen for Dande Music.
 *
 * Strictly separate from Echo Music's YouTube Music WebView `LoginScreen.kt`.
 * - No anonymous/guest bypass.
 * - No Mobile OTP button (SMS provider is not configured on Supabase).
 * - Google Sign-In is primary and uses real `BuildConfig.GOOGLE_WEB_CLIENT_ID` when configured.
 * - Email + Password is the live working Supabase authentication fallback.
 */
@Composable
fun DandeAuthScreen(
  isLoading: Boolean,
  isGoogleConfigured: Boolean,
  errorMessage: String?,
  infoMessage: String?,
  onGoogleIdToken: (String) -> Unit,
  onGoogleError: (String) -> Unit,
  onEmailSignIn: (String, String) -> Unit,
  onEmailSignUp: (String, String) -> Unit,
  onForgotPassword: (String) -> Unit = {},
  onClearMessages: () -> Unit,
) {
  val isNothing = MaterialTheme.isNothingTheme
  val tokens = MaterialTheme.nothing
  val bgColor = if (isNothing) tokens.canvas else MaterialTheme.colorScheme.background
  val surface1 = if (isNothing) tokens.surface1 else MaterialTheme.colorScheme.surfaceContainerLow
  val borderColor = if (isNothing) tokens.border else MaterialTheme.colorScheme.outlineVariant
  val textPrimary = if (isNothing) tokens.textPrimary else MaterialTheme.colorScheme.onBackground
  val textSecondary = if (isNothing) tokens.textSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val accentColor = if (isNothing) NothingRed else MaterialTheme.colorScheme.primary

  var isSignUpMode by remember { mutableStateOf(false) }
  var email by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  var passwordVisible by remember { mutableStateOf(false) }
  var localValidationError by remember { mutableStateOf<String?>(null) }

  val launchGoogleSignIn =
    rememberGoogleSignInLauncher(
      onIdToken = onGoogleIdToken,
      onError = onGoogleError,
    )

  val activeError = localValidationError ?: errorMessage

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(bgColor)
        .safeDrawingPadding()
        .imePadding(),
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 28.dp),
      verticalArrangement = Arrangement.Center,
    ) {
      // Brand Header
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(accentColor))
        Text(
          text = "DANDE MUSIC",
          fontFamily = NothingFonts.DotMatrix,
          fontSize = 16.sp,
          letterSpacing = 1.6.sp,
          color = textPrimary,
        )
      }

      Spacer(Modifier.height(28.dp))

      Text(
        text = if (isSignUpMode) "CREATE\nACCOUNT" else "SIGN IN TO\nCONTINUE",
        fontFamily = NothingFonts.DotMatrix,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = 1.sp,
        color = textPrimary,
      )

      Spacer(Modifier.height(10.dp))

      Text(
        text = "Access your library, Friends, Music Statuses, Listen Together rooms, and synced chats. Your offline downloads stay safely on this device.",
        style = MaterialTheme.typography.bodyMedium,
        color = textSecondary,
        lineHeight = 21.sp,
      )

      Spacer(Modifier.height(28.dp))

      // Primary: Google Sign-In
      OutlinedButton(
        onClick = {
          localValidationError = null
          onClearMessages()
          launchGoogleSignIn()
        },
        enabled = !isLoading,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, borderColor),
        colors =
          ButtonDefaults.outlinedButtonColors(
            containerColor = surface1,
            contentColor = textPrimary,
          ),
        modifier = Modifier.fillMaxWidth().height(54.dp),
      ) {
        Icon(
          painter = painterResource(R.drawable.ic_google),
          contentDescription = null,
          tint = Color.Unspecified,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = "Continue with Google",
          fontWeight = FontWeight.SemiBold,
          style = MaterialTheme.typography.titleSmall,
        )
      }

      if (!isGoogleConfigured) {
        Spacer(Modifier.height(6.dp))
        Text(
          text = "Google OAuth client ID is not configured in this build yet — use Email & Password below.",
          style = MaterialTheme.typography.labelSmall,
          color = textSecondary,
          modifier = Modifier.padding(horizontal = 4.dp),
        )
      }

      Spacer(Modifier.height(22.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = borderColor)
        Text(
          text = "OR EMAIL",
          fontFamily = NothingFonts.Mono,
          fontSize = 11.sp,
          color = textSecondary,
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = borderColor)
      }

      Spacer(Modifier.height(18.dp))

      // Live Working Fallback: Email + Password
      Surface(
        color = surface1,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedTextField(
            value = email,
            onValueChange = {
              email = it
              localValidationError = null
              onClearMessages()
            },
            label = { Text("Email address") },
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
              ),
            shape = RoundedCornerShape(14.dp),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor,
                unfocusedBorderColor = borderColor,
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                cursorColor = accentColor,
                focusedLabelColor = accentColor,
                unfocusedLabelColor = textSecondary,
              ),
            modifier = Modifier.fillMaxWidth(),
          )

          OutlinedTextField(
            value = password,
            onValueChange = {
              password = it
              localValidationError = null
              onClearMessages()
            },
            label = { Text("Password") },
            singleLine = true,
            enabled = !isLoading,
            visualTransformation =
              if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
              ),
            trailingIcon = {
              IconButton(onClick = { passwordVisible = !passwordVisible }) {
                Icon(
                  painter =
                    painterResource(
                      if (passwordVisible) R.drawable.visibility_off else R.drawable.visibility,
                    ),
                  contentDescription = if (passwordVisible) "Hide password" else "Show password",
                  tint = textSecondary,
                )
              }
            },
            shape = RoundedCornerShape(14.dp),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor,
                unfocusedBorderColor = borderColor,
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                cursorColor = accentColor,
                focusedLabelColor = accentColor,
                unfocusedLabelColor = textSecondary,
              ),
            modifier = Modifier.fillMaxWidth(),
          )

          if (!activeError.isNullOrBlank()) {
            Surface(
              color = NothingRed.copy(alpha = 0.12f),
              border = BorderStroke(1.dp, NothingRed.copy(alpha = 0.4f)),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = activeError,
                style = MaterialTheme.typography.bodySmall,
                color = if (isNothing) Color.White else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }

          if (!infoMessage.isNullOrBlank()) {
            Surface(
              color = Color(0xFF22C55E).copy(alpha = 0.12f),
              border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.4f)),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = infoMessage,
                style = MaterialTheme.typography.bodySmall,
                color = textPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }

          Button(
            onClick = {
              val cleanEmail = email.trim()
              when {
                !DandeAuthLogic.isValidEmail(cleanEmail) ->
                  localValidationError = "Please enter a valid email address."
                !DandeAuthLogic.isValidPassword(password) ->
                  localValidationError = "Password must be at least 6 characters."
                isSignUpMode -> {
                  localValidationError = null
                  onEmailSignUp(cleanEmail, password)
                }
                else -> {
                  localValidationError = null
                  onEmailSignIn(cleanEmail, password)
                }
              }
            },
            enabled = !isLoading,
            shape = RoundedCornerShape(999.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = accentColor,
                contentColor = Color.White,
              ),
            modifier = Modifier.fillMaxWidth().height(52.dp),
          ) {
            if (isLoading) {
              CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp),
              )
            } else {
              Text(
                text = if (isSignUpMode) "CREATE ACCOUNT" else "SIGN IN",
                fontFamily = NothingFonts.Mono,
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          if (!isSignUpMode) {
            TextButton(
              onClick = {
                val cleanEmail = email.trim()
                if (!DandeAuthLogic.isValidEmail(cleanEmail)) {
                  localValidationError = "Enter your email address above first to reset your password."
                } else {
                  localValidationError = null
                  onForgotPassword(cleanEmail)
                }
              },
              enabled = !isLoading,
              modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
              Text(
                text = "Forgot password?",
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
              )
            }
          }

          TextButton(
            onClick = {
              isSignUpMode = !isSignUpMode
              localValidationError = null
              onClearMessages()
            },
            enabled = !isLoading,
            modifier = Modifier.align(Alignment.CenterHorizontally),
          ) {
            Text(
              text =
                if (isSignUpMode) "Already have an account? Sign In"
                else "New here? Create an account",
              style = MaterialTheme.typography.labelLarge,
              color = textSecondary,
            )
          }
        }
      }
    }
  }
}

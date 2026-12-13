package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BiometricLockScreen
import com.example.ui.theme.VaultLedgerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthNavigationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `AuthScreen renders Google Sign-In Only branding and triggers Continue with Google without legacy auth options`() {
        var googleSignInClicks = 0

        composeRule.setContent {
            VaultLedgerTheme {
                AuthScreen(
                    isSigningIn = false,
                    errorMessage = null,
                    infoMessage = null,
                    onContinueWithGoogle = { googleSignInClicks++ },
                    onClearMessages = {}
                )
            }
        }

        composeRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        composeRule.onNodeWithText("VaultLedger").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        assertEquals(1, googleSignInClicks)

        // Confirm Email/Password, Create Account, Forgot Password, and Phone Login are NOT present
        composeRule.onNodeWithTag("auth_email_input").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_password_input").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_mode_register").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_forgot_password_button").assertDoesNotExist()
        composeRule.onNodeWithText("Create Account").assertDoesNotExist()
        composeRule.onNodeWithText("Forgot Password?").assertDoesNotExist()
        composeRule.onNodeWithText("Phone Login").assertDoesNotExist()
    }

    @Test
    fun `AuthScreen displays loading state during Google Sign-In and surfaces authentication error feedback`() {
        composeRule.setContent {
            VaultLedgerTheme {
                AuthScreen(
                    isSigningIn = true,
                    errorMessage = "Access denied: your Google account must have a verified email address.",
                    infoMessage = null,
                    onContinueWithGoogle = {},
                    onClearMessages = {}
                )
            }
        }

        composeRule.onNodeWithTag("auth_loading_indicator").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_error_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button").assertDoesNotExist()
    }

    @Test
    fun `BiometricLockScreen protects authenticated sessions and wires unlock and sign-out callbacks`() {
        var unlockClicks = 0
        var signedOut = false

        composeRule.setContent {
            VaultLedgerTheme {
                BiometricLockScreen(
                    displayName = "Alice",
                    errorMessage = "Biometric authentication cancelled.",
                    onUnlockClick = { unlockClicks++ },
                    onSignOutClick = { signedOut = true }
                )
            }
        }

        composeRule.onNodeWithTag("biometric_lock_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("biometric_lock_error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("biometric_unlock_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("biometric_sign_out_button").performScrollTo().assertIsEnabled().performClick()

        assertEquals(1, unlockClicks)
        assertTrue(signedOut)
    }
}

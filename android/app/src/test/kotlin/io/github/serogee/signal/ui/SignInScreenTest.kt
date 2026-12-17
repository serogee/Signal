package io.github.serogee.signal.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.serogee.signal.data.AccountState
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInScreenTest : Screenshots() {
    private val pressed = mutableListOf<String>()

    private fun open(state: AccountState, busy: Boolean = false) = show {
        SignInScreen(state, busy, { pressed += "sign in" }, { pressed += "try again" }, { pressed += "other" })
    }

    @Test
    fun `signed out`() {
        open(AccountState.SignedOut())
        compare("sign-in")
        compose.onNodeWithText("Sign in with Google").performClick()
        assertEquals(listOf("sign in"), pressed)
    }

    @Test
    fun `an account without access`() {
        open(AccountState.NoAccess("someone@example.com", "Could not check. Look at your connection."))
        compare("sign-in-no-access")
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Use another account").performClick()
        assertEquals(listOf("try again", "other"), pressed)
    }

    @Test
    fun `waiting for Google`() {
        open(AccountState.SignedOut(), busy = true)
        compose.onNode(hasText("Signing in") or hasClickAction()).assertIsNotEnabled()
    }
}

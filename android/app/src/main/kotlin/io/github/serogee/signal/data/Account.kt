package io.github.serogee.signal.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import io.github.serogee.signal.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

sealed interface AccountState {
    data class SignedOut(val problem: String? = null) : AccountState

    /** Signed in, but "npm run firebase:owner" has not marked this account. */
    data class NoAccess(val email: String, val problem: String? = null) : AccountState
    data object Owner : AccountState
}

/** Google sign-in, and whether the account may read the data. The Firestore rules check the same mark. */
class Account(private val auth: FirebaseAuth, private val saved: SharedPreferences) {
    private val current = MutableStateFlow(
        when {
            auth.currentUser == null -> AccountState.SignedOut()
            // Remembered, so that the app opens without internet. Firestore still refuses anyone else.
            saved.getBoolean(OWNER, false) -> AccountState.Owner
            else -> AccountState.NoAccess(auth.currentUser?.email.orEmpty())
        },
    )
    val state: StateFlow<AccountState> = current

    /** [context] is the screen's activity. */
    suspend fun signIn(context: Context) {
        val token = try {
            googleToken(context) ?: return
        } catch (error: SignInException) {
            current.value = AccountState.SignedOut(error.message)
            return
        }
        try {
            auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        } catch (_: FirebaseException) {
            current.value = AccountState.SignedOut("Sign-in did not work. Check your connection.")
            return
        }
        checkAccess()
    }

    /** Asks Firebase for the account's marks again. They change only in a new token. */
    suspend fun checkAccess() {
        val user = auth.currentUser
        if (user == null) {
            current.value = AccountState.SignedOut()
            return
        }
        val owner = try {
            user.getIdToken(true).await().claims["owner"] == true
        } catch (_: FirebaseException) {
            if (current.value != AccountState.Owner) {
                current.value = AccountState.NoAccess(user.email.orEmpty(), "Could not check. Look at your connection.")
            }
            return
        }
        saved.edit { putBoolean(OWNER, owner) }
        current.value = if (owner) AccountState.Owner else AccountState.NoAccess(user.email.orEmpty())
    }

    fun signOut() {
        auth.signOut()
        saved.edit { remove(OWNER) }
        current.value = AccountState.SignedOut()
    }

    /** Asks for a Google account. Returns null when the window is closed without one. */
    private suspend fun googleToken(context: Context): String? {
        val client = context.getString(R.string.default_web_client_id)
        if (client.isEmpty()) throw SignInException("This build has no google-services.json. See docs/SETUP.md.")
        val option = GetSignInWithGoogleOption.Builder(client).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(context).getCredential(context, request).credential
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (_: GetCredentialCancellationException) {
            null
        } catch (_: NoCredentialException) {
            throw SignInException("Add a Google account to this phone first.")
        } catch (_: GetCredentialException) {
            throw SignInException("Google sign-in did not work. Check your connection and Google Play services.")
        }
    }

    private class SignInException(message: String) : Exception(message)

    private companion object {
        const val OWNER = "owner"
    }
}

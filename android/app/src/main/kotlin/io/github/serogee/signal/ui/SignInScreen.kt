package io.github.serogee.signal.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.serogee.signal.data.AccountState
import io.github.serogee.signal.ui.theme.Colors
import io.github.serogee.signal.ui.theme.Icon
import io.github.serogee.signal.ui.theme.IconView
import io.github.serogee.signal.ui.theme.Txt

/** Sign-in, and the same screen for an account without access. [busy] is true while Google or Firebase answers. */
@Composable
fun SignInScreen(
    state: AccountState,
    busy: Boolean,
    onSignIn: () -> Unit,
    onTryAgain: () -> Unit,
    onOtherAccount: () -> Unit,
) {
    val noAccess = state as? AccountState.NoAccess
    val problem = noAccess?.problem ?: (state as? AccountState.SignedOut)?.problem
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(72.dp).border(1.dp, Colors.Tag, RoundedCornerShape(19.dp)), Alignment.Center) {
            IconView(Icon.Trend, 44, Colors.Green, 2.6)
        }
        Spacer(Modifier.height(16.dp))
        Txt(if (noAccess == null) "V-Signal" else "No access", size = 18, weight = FontWeight.SemiBold)
        if (noAccess != null) Txt(noAccess.email, Modifier.padding(top = 4.dp), 13, Colors.Muted)
        Spacer(Modifier.weight(1f))
        if (problem != null) {
            Txt(problem, Modifier.padding(bottom = 16.dp), 13, Colors.Red, align = TextAlign.Center, maxLines = 3)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (noAccess == null) {
                WideButton(if (busy) "Signing in" else "Sign in with Google", onSignIn, enabled = !busy)
            } else {
                WideButton(if (busy) "Checking" else "Try again", onTryAgain, enabled = !busy)
                WideButton("Use another account", onOtherAccount, main = false, enabled = !busy)
            }
        }
    }
}

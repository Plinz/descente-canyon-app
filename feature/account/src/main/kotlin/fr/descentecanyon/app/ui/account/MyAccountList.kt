package fr.descentecanyon.app.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.CanyonProposal
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.ui.design.DcTabHeader
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags

/** The cards of the tab, from the account to the settings. */
@Composable
internal fun AccountList(
    state: MyAccountUiState,
    dataActions: AccountDataActions,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenMemberProfile: (String) -> Unit,
    onImportFromSite: () -> Unit,
    onEditIdentity: () -> Unit,
    onForgetIdentity: () -> Unit,
    onOpenNotifications: () -> Unit,
    onProposeCanyon: () -> Unit,
    onOpenCanyon: (Int) -> Unit,
    onWithdraw: (CanyonProposal) -> Unit,
    onOpenPendingDebits: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenLogbook: (LogbookTab) -> Unit,
    onClearData: () -> Unit,
    onOpenSettings: () -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(TestTags.MY_ACCOUNT_LIST),
        contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") { DcTabHeader(title = stringResource(R.string.account_title)) }
        val isConnected = state.authState is AuthState.Connected
        item(key = "account") {
            AccountCard(
                authState = state.authState,
                member = state.member,
                onLogin = onLogin,
                onLogout = onLogout,
                onOpenProfile = onOpenMemberProfile,
                // The user's list of the site fills the logbook (in the Sorties tab).
                siteImport = if (isConnected) {
                    (
                        {
                            SiteImportRow(state = state, onImportFromSite = onImportFromSite)
                        }
                        )
                } else {
                    null
                },
            )
        }
        state.contributorIdentity?.let { identity ->
            item(key = "identity") {
                ContributorIdentityCard(identity = identity, onEdit = onEditIdentity, onForget = onForgetIdentity)
            }
        }
        item(key = "follows") {
            FollowsSection(follows = state.follows, onOpenNotifications = onOpenNotifications)
        }
        // Shown while proposals or messages can be sent, as long as earlier ones are listed, and while reports wait.
        if (state.canPropose || state.proposals.isNotEmpty() || state.pendingDebitCount > 0 || state.canSendFeedback ||
            state.feedback.isNotEmpty()
        ) {
            item(key = "proposals") {
                ProposalsSection(
                    canPropose = state.canPropose,
                    proposals = state.proposals,
                    onPropose = onProposeCanyon,
                    onOpenCanyon = onOpenCanyon,
                    onWithdraw = onWithdraw,
                    pendingDebitCount = state.pendingDebitCount,
                    onOpenPendingDebits = onOpenPendingDebits,
                    canSendFeedback = state.canSendFeedback,
                    feedback = state.feedback,
                    onOpenFeedback = onOpenFeedback,
                )
            }
        }
        if (state.memoCount > 0) {
            item(key = "memos") { MemosSummary(state = state, onOpen = { onOpenLogbook(LogbookTab.CANYONS) }) }
        }
        item(key = "data") {
            AccountDataSection(actions = dataActions, onClearData = onClearData)
        }
        item(key = "settings") {
            AccountSection(stringResource(R.string.settings_title)) {
                AccountRow(
                    icon = Icons.Default.Settings,
                    title = stringResource(R.string.settings_title),
                    subtitle = stringResource(R.string.account_settings_hint),
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag(TestTags.MY_ACCOUNT_SETTINGS),
                )
            }
        }
    }
}

@Composable
private fun FollowsSection(follows: FollowCounts, onOpenNotifications: () -> Unit) {
    AccountSection(
        stringResource(R.string.account_section_follows),
        modifier = Modifier.testTag(TestTags.MY_ACCOUNT_FOLLOWS),
    ) {
        DcHint(
            hint = Hint.ME_FOLLOWS,
            title = stringResource(R.string.account_section_follows),
            text = stringResource(R.string.hint_me_follows_body),
        ) {
            AccountRow(
                icon = Icons.Default.Notifications,
                title = stringResource(R.string.notifications_screen_title),
                subtitle = if (follows.total > 0) {
                    stringResource(
                        R.string.account_follows_summary,
                        follows.canyons,
                        follows.forumCategories,
                        follows.forumThreads,
                        follows.members,
                    )
                } else {
                    stringResource(R.string.account_follows_none)
                },
                onClick = onOpenNotifications,
            )
        }
    }
}

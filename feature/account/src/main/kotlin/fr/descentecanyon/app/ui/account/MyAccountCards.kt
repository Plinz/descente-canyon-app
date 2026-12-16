package fr.descentecanyon.app.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.descentecanyon.app.core.ui.R
import fr.descentecanyon.app.domain.model.AuthState
import fr.descentecanyon.app.domain.model.ContributorIdentity
import fr.descentecanyon.app.domain.model.ForumUser
import fr.descentecanyon.app.domain.model.Hint
import fr.descentecanyon.app.ui.design.DcCard
import fr.descentecanyon.app.ui.design.LocalDcColors
import fr.descentecanyon.app.ui.onboarding.DcHint
import fr.descentecanyon.app.ui.test.TestTags

@Composable
internal fun AccountCard(
    authState: AuthState,
    member: ForumUser?,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onOpenProfile: (String) -> Unit,
    siteImport: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDcColors.current
    DcCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
        val username = when (authState) {
            is AuthState.Connected -> authState.username
            is AuthState.SessionExpired -> authState.username
            else -> null
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier.size(52.dp).background(colors.primaryAction.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (username != null) {
                    Text(
                        username.first().uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.primaryAction,
                    )
                } else {
                    Icon(
                        Icons.Default.AccountCircle,
                        contentDescription = null,
                        tint = colors.primaryAction,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = username ?: stringResource(R.string.account_disconnected_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when (authState) {
                        is AuthState.Connected -> stringResource(R.string.account_connected_subtitle)
                        is AuthState.SessionExpired -> stringResource(R.string.account_session_expired)
                        else -> stringResource(R.string.account_disconnected_body)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (authState is AuthState.SessionExpired) MaterialTheme.colorScheme.error else colors.textSecondary,
                )
                if (member != null && authState is AuthState.Connected) {
                    Text(
                        listOf(
                            pluralStringResource(R.plurals.account_member_reports, member.debitReportCount, member.debitReportCount),
                            pluralStringResource(R.plurals.account_member_posts, member.forumPostCount, member.forumPostCount),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            when (authState) {
                is AuthState.Connected -> {
                    if (member != null) {
                        TextButton(onClick = { onOpenProfile(member.username) }) { Text(stringResource(R.string.account_open_profile)) }
                    }
                    OutlinedButton(onClick = onLogout) { Text(stringResource(R.string.account_logout)) }
                }

                is AuthState.SessionExpired -> Button(onClick = onLogin) { Text(stringResource(R.string.account_relogin)) }

                AuthState.Loading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))

                else -> DcHint(
                    hint = Hint.ME_ACCOUNT,
                    title = stringResource(R.string.tour_account_title),
                    text = stringResource(R.string.hint_me_account_body),
                ) {
                    Button(onClick = onLogin) { Text(stringResource(R.string.debit_login_prompt_button)) }
                }
            }
        }
        siteImport?.let { row ->
            HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(top = 8.dp))
            row()
        }
    }
}

@Composable
internal fun ContributorIdentityCard(identity: ContributorIdentity, onEdit: () -> Unit, onForget: () -> Unit) {
    AccountSection(stringResource(R.string.account_identity_title)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Default.Person, contentDescription = null, tint = LocalDcColors.current.textSecondary)
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(identity.name, style = MaterialTheme.typography.bodyLarge)
                identity.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalDcColors.current.textSecondary) }
            }
        }
        Text(
            stringResource(R.string.account_identity_body),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDcColors.current.textSecondary,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onForget) { Text(stringResource(R.string.account_identity_forget)) }
            TextButton(onClick = onEdit) { Text(stringResource(R.string.account_identity_edit)) }
        }
    }
}

/** The outings of the user's list on the site, into the logbook. */
@Composable
internal fun SiteImportRow(state: MyAccountUiState, onImportFromSite: () -> Unit) {
    AccountRow(
        icon = Icons.Default.CloudDownload,
        title = stringResource(R.string.account_import_site),
        subtitle = stringResource(
            if (state.isImportingFromSite) R.string.account_import_site_running else R.string.account_import_site_hint,
        ),
        onClick = onImportFromSite.takeUnless { state.isImportingFromSite },
        trailing = {
            if (state.isImportingFromSite) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        },
        modifier = Modifier.testTag(TestTags.MY_ACCOUNT_IMPORT_SITE),
    )
}

@Composable
internal fun MemosSummary(state: MyAccountUiState, onOpen: () -> Unit) {
    val colors = LocalDcColors.current
    AccountSection(stringResource(R.string.account_section_memos)) {
        AccountRow(
            icon = Icons.AutoMirrored.Filled.StickyNote2,
            title = pluralStringResource(R.plurals.account_memo_count, state.memoCount, state.memoCount),
            onClick = onOpen,
        )
        state.recentMemos.forEach { memo ->
            Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 4.dp)) {
                Text(memo.canyonName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    memo.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ContributorIdentityDialog(identity: ContributorIdentity?, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(identity?.name.orEmpty()) }
    var email by rememberSaveable { mutableStateOf(identity?.email.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.account_identity_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_IDENTITY_LENGTH) },
                    label = { Text(stringResource(R.string.debit_observer_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.take(MAX_IDENTITY_LENGTH) },
                    label = { Text(stringResource(R.string.debit_observer_email)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, email) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MAX_IDENTITY_LENGTH = 120

package app.gooz.android.ui

import app.gooz.android.R
import app.gooz.android.i18n.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext

/** Continuous directory; tapping an identity opens its social profile. */
@Composable
internal fun FollowingList(state: FollowingState, onOpen: (AccountProfile) -> Unit, onReceive: () -> Unit,
    modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val strings = rememberStrings()
    val filterKey = "${state.platform}:${state.cluesOnly}:${state.query}"
    var previousFilter by rememberSaveable { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (previousFilter != filterKey) {
            listState.scrollToItem(0)
            previousFilter = filterKey
        }
    }
    LazyColumn(modifier.fillMaxWidth().testTag("following-list"), state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        if (state.filtered.isEmpty()) item(key = "empty", contentType = "empty") {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (!state.ready) strings[R.string.text_preparing_your_list] else if (state.total == 0) strings[R.string.text_bring_your_favourite_artists] else strings[R.string.text_no_matching_accounts], style = MaterialTheme.typography.titleMedium)
                Text(if (state.total == 0) strings[R.string.text_connect_to_the_same_wi_fi_and_send_your_list_from_the_desktop_ext] else strings[R.string.text_try_other_keywords_or_change_the_platform_and_clue_filters], color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.ready && state.total == 0) AppTextButton(onReceive, enabled = state.busy == null) { Text(strings[R.string.text_start_receiving]) }
            }
        }
        items(state.filtered, key = { it.account.key }, contentType = { "account" }) { profile ->
            FollowingPerson(profile) { onOpen(profile) }
        }
    }
}

@Composable
private fun FollowingPerson(profile: AccountProfile, onOpen: () -> Unit) {
    val strings = rememberStrings()
    val account = profile.account
    val clueLabel = remember(profile.clues, strings) {
        profile.clues.firstOrNull()?.let { clue -> listOfNotNull(clue.event, strings.day(clue.day), clue.booth,
            strings.resolve(clue.context.label).takeIf { clue.context != ClueContext.DECLARED }).joinToString(" · ") }
    }
    Column(Modifier.fillMaxWidth().testTag("following-person-${account.key}")) {
        AccountSummary(profile, Modifier.fillMaxWidth().testTag("following-account-${account.key}")
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = strings[R.string.text_open_profile, account.platform.label], onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 12.dp), footer = clueLabel)
        HorizontalDivider(Modifier.padding(start = 66.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

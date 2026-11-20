package app.gooz.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.*
import app.gooz.android.i18n.rememberStrings
import java.text.DateFormat
import java.util.Date

@Composable internal fun AiRunReportPanel(report: AiRunReport) {
    val strings = rememberStrings()
    var visible by rememberSaveable(report.startedAt) { mutableIntStateOf(0) }
    val counts = report.rows.groupingBy { it.outcome }.eachCount()
    val title = when (report.status) {
        AiRunStatus.RUNNING -> R.string.ai_report_running
        AiRunStatus.FINISHED -> R.string.ai_report_finished
        AiRunStatus.PARTIAL -> R.string.ai_report_partial
        AiRunStatus.FAILED -> R.string.ai_report_failed
        AiRunStatus.STOPPED -> R.string.ai_report_stopped
        AiRunStatus.INTERRUPTED -> R.string.ai_report_interrupted
    }
    SettingsGroup {
        Column(Modifier.padding(16.dp).testTag("ai-report"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(strings[title], style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(listOf(report.event, report.model, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(report.startedAt))).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (report.requests == 0) strings[R.string.ai_no_request] else strings[R.string.ai_api_responses, report.responses, report.requests],
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("ai-report-api"))
            if (report.truncatedResponses > 0) Text(strings[R.string.ai_truncated_responses, report.truncatedResponses],
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("ai-report-truncated"))
            if (report.cached > 0) Text(strings[R.string.ai_cached_count, report.cached], style = MaterialTheme.typography.bodySmall)
            val metrics = listOf(
                R.string.ai_outcome_added to (counts[AiOutcome.ADDED] ?: 0),
                R.string.ai_outcome_existing to (counts[AiOutcome.EXISTING] ?: 0),
                R.string.ai_outcome_no_match to (counts[AiOutcome.NO_MATCH] ?: 0),
                R.string.ai_outcome_rejected to (counts[AiOutcome.REJECTED] ?: 0),
                R.string.ai_outcome_protected to (counts[AiOutcome.PROTECTED] ?: 0),
                R.string.ai_report_pending to report.remaining,
            )
            metrics.chunked(3).forEach { group -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { (label, count) -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(count.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(strings[label], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            } }
            if (report.inputTokens != null || report.outputTokens != null) Text(strings[R.string.ai_token_usage,
                report.inputTokens?.toString() ?: "—", report.outputTokens?.toString() ?: "—"], style = MaterialTheme.typography.bodySmall)
            report.reasoningTokens?.let { Text(strings[R.string.ai_reasoning_usage, it], style = MaterialTheme.typography.bodySmall) }
            if (report.status != AiRunStatus.RUNNING) Text(strings[R.string.ai_report_duration, report.durationMs / 1000], style = MaterialTheme.typography.bodySmall)
            report.problem?.let { value -> LlmProblem.entries.find { it.name == value } }?.let {
                Text(strings.resolve(llmError(LlmFailure(it, report.httpStatus))), style = MaterialTheme.typography.bodyMedium)
            }
            if (report.responses > 0 && report.rows.isNotEmpty() && report.rows.all { it.outcome == AiOutcome.NO_MATCH }) {
                Text(strings[R.string.ai_empty_result], style = MaterialTheme.typography.bodyMedium)
            }
            if (report.rows.isNotEmpty()) AppTextButton({ visible = if (visible == 0) 20 else 0 }, Modifier.testTag("ai-report-details")) {
                Text(strings[if (visible == 0) R.string.ai_view_results else R.string.ai_hide_results])
            }
        }
    }
    if (visible > 0) SettingsGroup {
        report.rows.take(visible).forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant, thickness = .5.dp)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.name, style = MaterialTheme.typography.titleSmall)
                Text(strings[when (row.outcome) {
                    AiOutcome.ADDED -> R.string.ai_outcome_added
                    AiOutcome.EXISTING -> R.string.ai_outcome_existing
                    AiOutcome.NO_MATCH -> R.string.ai_outcome_no_match
                    AiOutcome.REJECTED -> R.string.ai_outcome_rejected
                    AiOutcome.PROTECTED -> R.string.ai_outcome_protected
                    AiOutcome.INCOMPLETE -> R.string.ai_outcome_incomplete
                }], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                row.locations.forEach { place -> Text(listOfNotNull(place.booth, place.day?.let { strings[R.string.event_day, it] }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (report.rows.size > visible) AppTextButton({ visible += 20 }) { Text(strings[R.string.ai_more_results]) }
    }
}

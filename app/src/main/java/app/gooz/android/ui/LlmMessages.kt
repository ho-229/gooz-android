package app.gooz.android.ui

import app.gooz.android.R
import app.gooz.android.analysis.*
import app.gooz.android.i18n.UiText

internal fun llmError(error: LlmFailure): UiText {
    val reason = UiText(when (error.problem) {
        LlmProblem.AUTH -> R.string.ai_error_auth
        LlmProblem.QUOTA -> R.string.ai_error_quota
        LlmProblem.RATE_LIMIT -> R.string.ai_error_rate
        LlmProblem.ENDPOINT -> R.string.ai_error_endpoint
        LlmProblem.CONTEXT -> R.string.ai_error_context
        LlmProblem.TRUNCATED -> R.string.ai_error_truncated
        LlmProblem.RESPONSE -> R.string.ai_error_response
        LlmProblem.REFUSED -> R.string.ai_error_refused
        LlmProblem.TIMEOUT -> R.string.ai_error_timeout
        LlmProblem.NETWORK -> R.string.ai_error_network
        LlmProblem.SERVICE -> R.string.ai_error_service
        LlmProblem.STORAGE -> R.string.ai_error_storage
    })
    return error.status?.let { UiText(R.string.ai_error_http, reason, it) } ?: reason
}


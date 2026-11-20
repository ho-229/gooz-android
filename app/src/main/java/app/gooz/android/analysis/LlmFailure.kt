package app.gooz.android.analysis

import app.gooz.android.network.HttpFailure
import java.io.IOException
import java.net.SocketTimeoutException

internal enum class LlmProblem { AUTH, QUOTA, RATE_LIMIT, ENDPOINT, CONTEXT, TRUNCATED, RESPONSE, REFUSED, TIMEOUT, NETWORK, SERVICE, STORAGE }

internal class LlmFailure(val problem: LlmProblem, val status: Int? = null, val retrySeconds: Long? = null) : Exception(problem.name) {
    companion object {
        fun from(error: Exception): LlmFailure = when (error) {
            is LlmFailure -> error
            is HttpFailure -> {
                val hint = "${error.errorCode} ${error.detail}".lowercase()
                val problem = when {
                    error.status == 402 || Regex("insufficient_quota|allocationquota|arrearage|credit|balance|billing|余额|欠费").containsMatchIn(hint) -> LlmProblem.QUOTA
                    error.status in listOf(401, 403) -> LlmProblem.AUTH
                    error.status == 413 || (error.status in listOf(400, 422) && Regex("context|token.*(exceed|limit|maximum)|input.*(long|length)|上下文").containsMatchIn(hint)) -> LlmProblem.CONTEXT
                    error.status == 429 -> LlmProblem.RATE_LIMIT
                    error.status == 408 -> LlmProblem.TIMEOUT
                    error.status >= 500 -> LlmProblem.SERVICE
                    else -> LlmProblem.ENDPOINT
                }
                LlmFailure(problem, error.status, error.retryAfterSeconds)
            }
            is SocketTimeoutException -> LlmFailure(LlmProblem.TIMEOUT)
            is IOException -> LlmFailure(LlmProblem.NETWORK)
            else -> LlmFailure(LlmProblem.RESPONSE)
        }
    }
}

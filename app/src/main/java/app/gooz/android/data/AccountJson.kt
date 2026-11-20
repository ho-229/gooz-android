package app.gooz.android.data

import app.gooz.android.R
import app.gooz.android.i18n.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.InputStream
import java.util.Locale

class ImportException(val text: UiText) : Exception("Import error ${text.id}")

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@JsonIgnoreUnknownKeys
@Serializable
internal data class FollowingFile(val schemaVersion: Int, val coverage: String, val accounts: List<JsonElement>)

object AccountJson {
    const val MAX_BYTES = 32 * 1024 * 1024
    const val MAX_ACCOUNTS = 50_000
    private val idPattern = Regex("[1-9][0-9]{0,24}")
    private val handlePattern = Regex("[a-zA-Z0-9_]{1,15}")

    fun read(input: InputStream): List<Account> {
        val bytes = input.readBounded(MAX_BYTES) {
            throw ImportException(UiText(R.string.text_file_exceeds_32_mb_import_in_smaller_batches))
        }
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: Exception) { throw ImportException(UiText(R.string.text_the_file_is_not_valid_utf_8_text)) }
        return decode(text)
    }

    fun decode(text: String): List<Account> {
        val file = try {
            dataJson.decodeFromString<FollowingFile>(text.removePrefix("\uFEFF"))
        } catch (_: Exception) {
            throw ImportException(UiText(R.string.text_invalid_json_choose_a_complete_gooz_export_file))
        }
        return accounts(file)
    }

    internal fun accounts(file: FollowingFile): List<Account> {
        checkImport(file.schemaVersion == 1, R.string.text_unsupported_file_version_use_a_gooz_version_1_export)
        checkImport(file.coverage == "partial", R.string.text_the_list_scope_is_missing_or_invalid)
        checkImport(file.accounts.size <= MAX_ACCOUNTS, R.string.text_import_up_to_50_000_accounts_at_a_time)
        return file.accounts.mapIndexed { index, record ->
            try {
                val account = dataJson.decodeFromJsonElement<Account>(record).validated()
                val fields = record.jsonObject
                checkImport(fields["key"] == JsonPrimitive(account.key) && fields["profileUrl"] == JsonPrimitive(account.profileUrl),
                    R.string.text_account_key_or_profile_url_does_not_match_its_identity)
                account
            } catch (error: Exception) {
                val reason = (error as? ImportException)?.text ?: UiText(R.string.text_export_the_file_again)
                throw ImportException(UiText(R.string.text_account_is_invalid, index + 1, reason))
            }
        }
    }

    private fun checkImport(valid: Boolean, message: Int) {
        if (!valid) throw ImportException(UiText(message))
    }

    private fun Account.validated(): Account {
        checkImport(platformUserId == null || idPattern.matches(platformUserId), R.string.text_user_ids_must_be_numeric_strings)
        checkImport(handle == null || handlePattern.matches(handle), R.string.text_invalid_username_format)
        if (platform == Platform.PIXIV) checkImport(platformUserId != null && handle == null, R.string.text_pixiv_accounts_require_a_stable_user_id)
        else checkImport(platformUserId != null || handle != null, R.string.text_the_x_account_has_no_id_or_username)
        checkImport(firstSeenAt <= lastSeenAt, R.string.text_invalid_timestamp_order)
        checkImport(sources.isNotEmpty(), R.string.text_account_source_cannot_be_empty)
        checkImport(sources.all { it in allowedSources }, R.string.text_invalid_account_source)
        require((displayName?.length ?: 0) <= 1000 && (bio?.length ?: 0) <= 20_000 && (avatarUrl?.length ?: 0) <= 2048)
        if (pinnedPosts != null) {
            require(platform == Platform.X && pinnedPosts.size <= 5)
            require(pinnedPosts.all { idPattern.matches(it.id) && it.text.length <= 25_000 })
        }
        EventEdits.validate(eventEdits)
        return copy(handle = handle?.lowercase(Locale.ROOT), avatarUrl = AvatarUrl.accepted(avatarUrl, platform),
            pinnedPosts = pinnedPosts?.distinctBy { it.id })
    }

    private val allowedSources = setOf("manual", "page", "api")

    fun encode(accounts: List<Account>): String = dataJson.encodeToString(payload(accounts))

    internal fun payload(accounts: List<Account>): FollowingFile {
        val records = accounts.map { account ->
            JsonObject(dataJson.encodeToJsonElement(account).jsonObject + mapOf(
                "key" to JsonPrimitive(account.key), "profileUrl" to JsonPrimitive(account.profileUrl)))
        }
        return FollowingFile(1, "partial", records)
    }
}

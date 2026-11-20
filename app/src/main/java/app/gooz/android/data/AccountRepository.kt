package app.gooz.android.data

import app.gooz.android.R
import app.gooz.android.i18n.*
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Call on an IO dispatcher; the ViewModel serializes all reads/writes. */
class AccountRepository(directory: File) {
    private val file = AtomicFile(File(directory, "following-v1.json"))

    fun load(): List<Account> {
        val stream = try { file.openRead() } catch (error: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw error
            return emptyList()
        }
        return stream.use(AccountJson::read)
    }

    fun save(accounts: List<Account>) {
        if (accounts.size > AccountJson.MAX_ACCOUNTS) throw ImportException(UiText(R.string.text_up_to_50_000_accounts_can_be_stored_locally))
        val bytes = AccountJson.encode(accounts).toByteArray(Charsets.UTF_8)
        if (bytes.size > AccountJson.MAX_BYTES) throw ImportException(UiText(R.string.text_the_merged_list_exceeds_32_mb_and_cannot_be_saved))
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }
}

package app.gooz.android.ui

import android.app.Application
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.gooz.android.R
import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.i18n.*
import app.gooz.android.map.*
import app.gooz.android.map.booths.venueProfiles
import app.gooz.android.map.rules.EditionVocabulary
import app.gooz.android.map.rules.EventRules
import app.gooz.android.transfer.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ImportPreview(val received: Int, val result: MergeResult, val transferId: String? = null)
data class LanReceiveState(val address: String = "", val code: String = "", val paired: Boolean = false, val message: UiText = UiText(R.string.text_starting_receiver))
data class FollowingState(
    val ready: Boolean = false,
    val restoreCounts: Pair<Int, Int>? = null,
    val dataEpoch: Int = 0,
    val busy: UiText? = null,
    val query: String = "",
    val platform: Platform? = null,
    val cluesOnly: Boolean = false,
    val total: Int = 0,
    val allProfiles: List<AccountProfile> = emptyList(),
    val filtered: List<AccountProfile> = emptyList(),
    val filtering: Boolean = false,
    val preview: ImportPreview? = null,
    val message: UiText? = null,
    val error: UiText? = null,
    val lan: LanReceiveState? = null,
    val llmProgress: UiText? = null,
    val llmReport: AiRunReport? = null,
)

class FollowingViewModel @JvmOverloads constructor(
    application: Application,
    private val saved: SavedStateHandle,
    private val repository: AccountRepository = AccountRepository(application.filesDir),
    private val testLanPairs: LanPairStore? = null,
) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(FollowingState(
        query = saved["query"] ?: "",
        platform = Platform.entries.find { it.value == saved.get<String>("platform") },
        cluesOnly = saved["cluesOnly"] ?: false,
    ))
    val state = mutableState.asStateFlow()
    private val backups = UserBackupStore(application, repository)
    private var pendingBackup: UserBackup? = null
    private var profiles: List<AccountProfile> = emptyList()
    private var searchJob: Job? = null
    private var llmJob: Job? = null
    private var llmGeneration = 0
    private val reportMutex = Mutex()
    private var lanServer: LanHttpServer? = null
    private var lanSession: LanSession? = null
    private var lanExpiry: Job? = null
    private var lanGeneration = 0

    init {
        reload()
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) { LlmStore(getApplication()).report() }
            mutableState.update { if (it.llmReport == null) it.copy(llmReport = report) else it }
        }
    }

    private suspend fun recognitionData() = withContext(Dispatchers.IO) {
        val store = MapPackageStore(getApplication())
        val maps = store.maps()
        val selected = store.selected(maps)
        val editions = maps.sortedBy { it.key != selected?.key }.map { map ->
            val event = JSONObject(store.read(map, "event.json"))
            EditionVocabulary.fromEvent(event)
        }
        val assets = getApplication<Application>().assets
        val standalone = assets.list("maps/recognition").orEmpty().filter { it.endsWith(".json") }.map { file ->
            val data = assets.open("maps/recognition/$file").bufferedReader().use { JSONObject(it.readText()) }
            EditionVocabulary(null, data.getString("seriesId"), EventRules.parse(data, 0))
        }.filter { candidate -> editions.none { it.series == candidate.series } }
        RecognitionRules(editions + standalone, maps.associate { it.manifest.event to it.manifest.dates.map(java.time.LocalDate::parse) })
    }

    fun reload(clearError: Boolean = true): Job? {
        if (state.value.busy != null) return null
        return viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.text_reading_list), error = if (clearError) null else it.error) }
            try {
                val (recovered, accounts) = withContext(Dispatchers.IO) { backups.recover() to repository.load() }
                val rules = recognitionData()
                profiles = withContext(Dispatchers.Default) { LlmStore(getApplication()).enrich(accounts.map { AccountProfile.create(it, rules) }) }
                mutableState.update { it.copy(ready = true, total = profiles.size, allProfiles = profiles, dataEpoch = it.dataEpoch + if (recovered) 1 else 0) }
                search()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = UiText(R.string.text_could_not_read_the_local_list_the_original_file_is_preserved, errorMessage(error))) }
            } finally { mutableState.update { it.copy(busy = null) } }
        }
    }

    fun prepareImport(uri: Uri) {
        if (!state.value.ready || state.value.busy != null || state.value.preview != null) return
        viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.text_reading_and_checking_file), error = null, message = null, preview = null) }
            try {
                val incoming = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use(AccountJson::read)
                        ?: throw ImportException(UiText(R.string.text_cannot_open_this_file_choose_it_again))
                }
                val merged = withContext(Dispatchers.Default) { AccountMerger.merge(profiles.map { it.account }, incoming) }
                if (merged.accounts.size > AccountJson.MAX_ACCOUNTS) throw ImportException(UiText(R.string.text_the_merged_list_exceeds_50_000_accounts_import_fewer_accounts))
                mutableState.update { it.copy(preview = ImportPreview(incoming.size, merged)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = errorMessage(error)) }
            } finally { mutableState.update { it.copy(busy = null) } }
        }
    }

    fun confirmImport() {
        val preview = state.value.preview ?: return
        if (state.value.busy != null) return
        viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.text_saving_accounts_and_parsing_bios), error = null) }
            try {
                val rules = recognitionData()
                val next = withContext(Dispatchers.Default) {
                    LlmStore(getApplication()).enrich(preview.result.accounts.map { account ->
                        ensureActive()
                        AccountProfile.create(account, rules)
                    })
                }
                withContext(Dispatchers.IO) { repository.save(preview.result.accounts) }
                profiles = next
                preview.transferId?.let { lanSession?.complete(it, "saved", preview.result.added, preview.result.updated, next.size) }
                mutableState.update { it.copy(
                    preview = null, total = next.size, allProfiles = next,
                    message = UiText(R.string.text_saved_accounts_added_updated, next.size, preview.result.added, preview.result.updated),
                    lan = it.lan?.copy(message = UiText(R.string.text_list_saved_you_can_send_another)),
                ) }
                search()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = UiText(R.string.text_import_incomplete, errorMessage(error))) }
            } finally { mutableState.update { it.copy(busy = null) } }
        }
    }

    fun cancelImport() {
        if (state.value.busy != null) return
        state.value.preview?.transferId?.let { lanSession?.complete(it, "cancelled") }
        mutableState.update { it.copy(preview = null) }
    }

    fun startLan() {
        if (!state.value.ready || state.value.busy != null || state.value.preview != null || state.value.lan != null) return
        val generation = ++lanGeneration
        mutableState.update { it.copy(lan = LanReceiveState(), error = null) }
        viewModelScope.launch {
            var candidate: LanHttpServer? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val address = localWifiAddress(app) ?: throw ImportException(UiText(R.string.text_connect_phone_and_computer_to_the_same_wi_fi_or_connect_the_compu))
                    val pairs = testLanPairs ?: AndroidLanPairs(app)
                    val session = LanSession(pairs, onImport = { id, bytes -> runBlocking { prepareLanImport(generation, id, bytes) } }, onPaired = {
                        viewModelScope.launch { if (generation == lanGeneration) mutableState.update { it.copy(lan = it.lan?.copy(paired = true, message = UiText(R.string.text_computer_paired_waiting_for_your_list))) } }
                    }, deviceName = android.os.Build.MODEL)
                    val server = try { LanHttpServer(address, 47653, ::protocolText, session::handle) }
                        catch (_: java.net.BindException) { LanHttpServer(address, 0, ::protocolText, session::handle) }
                    candidate = server
                    Triple(server, session, pairs.read() != null)
                }
                if (generation != lanGeneration) { result.first.close(); return@launch }
                lanServer = result.first; lanSession = result.second
                mutableState.update { it.copy(lan = LanReceiveState(
                    address = result.first.address, code = result.second.code, paired = result.third,
                    message = if (result.third) UiText(R.string.text_paired_computer_remembered_ready_to_receive) else UiText(R.string.text_choose_find_phone_in_the_desktop_extension_then_enter_the_pairing),
                )) }
                lanExpiry = viewModelScope.launch { delay(600_000); stopLan(); mutableState.update { it.copy(message = UiText(R.string.text_local_transfer_expired_start_receiving_again_when_needed)) } }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (generation == lanGeneration) { stopLan(); mutableState.update { it.copy(error = (error as? ImportException)?.text ?: UiText(R.string.text_cannot_start_local_transfer_check_network_and_nearby_device_permi)) } }
            } finally { if (generation != lanGeneration || !isActive) candidate?.close() }
        }
    }

    private suspend fun prepareLanImport(generation: Int, id: String, bytes: ByteArray): JSONObject = withContext(Dispatchers.Main) {
        if (generation != lanGeneration || state.value.lan == null) throw LanHttpError(410, UiText(R.string.text_phone_stopped_receiving))
        if (!state.value.ready || state.value.busy != null || state.value.preview != null || pendingBackup != null) throw LanHttpError(409, UiText(R.string.text_phone_is_processing_a_list_try_sending_later))
        mutableState.update { it.copy(busy = UiText(R.string.text_checking_the_list_from_your_computer), error = null, message = null) }
        try {
            val incoming = withContext(Dispatchers.IO) { bytes.inputStream().use(AccountJson::read) }
            val merged = withContext(Dispatchers.Default) { AccountMerger.merge(profiles.map { it.account }, incoming) }
            if (merged.accounts.size > AccountJson.MAX_ACCOUNTS) throw ImportException(UiText(R.string.text_the_merged_list_exceeds_50_000_accounts))
            if (generation != lanGeneration) throw LanHttpError(410, UiText(R.string.text_phone_stopped_receiving))
            if (incoming.isEmpty()) throw ImportException(UiText(R.string.text_the_received_list_is_empty))
            mutableState.update { it.copy(preview = ImportPreview(incoming.size, merged, id), lan = it.lan?.copy(message = UiText(R.string.text_list_received_waiting_to_save))) }
            JSONObject().put("received", incoming.size).put("added", merged.added).put("updated", merged.updated).put("total", merged.accounts.size)
        } catch (error: ImportException) { throw LanHttpError(422, error.text) }
        finally { mutableState.update { it.copy(busy = null) } }
    }

    fun stopLan() {
        ++lanGeneration
        lanExpiry?.cancel(); lanExpiry = null
        lanServer?.close(); lanServer = null; lanSession = null
        mutableState.update { it.copy(lan = null, preview = if (it.preview?.transferId != null && it.busy == null) null else it.preview) }
    }
    fun forgetLanPair() {
        stopLan()
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { AndroidLanPairs(getApplication()).forget(); getApplication<Application>().getSharedPreferences("lan-outgoing", 0).edit().clear().commit() }; mutableState.update { it.copy(message = UiText(R.string.text_paired_computer_forgotten)) } }
            catch (_: Exception) { mutableState.update { it.copy(error = UiText(R.string.text_could_not_remove_pairing_try_again)) } }
        }
    }
    fun reportLanPermissionDenied() { mutableState.update { it.copy(error = UiText(R.string.text_local_transfer_needs_nearby_device_permission_allow_it_in_system)) } }
    override fun onCleared() { lanServer?.close(); super.onCleared() }

    fun prepareRestore(uri: Uri) {
        if (!state.value.ready || state.value.busy != null || state.value.preview != null) return
        viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.backup_restore)) }
            try {
                val backup = withContext(Dispatchers.IO) {
                    requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use(UserBackup::read)
                }
                pendingBackup = backup
                mutableState.update { it.copy(restoreCounts = backup.accounts.size to backup.editionCount) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = UiText(R.string.backup_invalid)) }
            } finally { mutableState.update { it.copy(busy = null) } }
        }
    }

    fun dismissRestore() {
        pendingBackup = null
        mutableState.update { it.copy(restoreCounts = null) }
    }

    fun restore() {
        val backup = pendingBackup ?: return
        if (state.value.busy != null) return
        dismissRestore()
        stopLan()
        stopLlm()
        viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.backup_restore), ready = false, dataEpoch = it.dataEpoch + 1) }
            try {
                withContext(Dispatchers.IO) { backups.restore(backup) }
                mutableState.update { it.copy(message = UiText(R.string.backup_restored)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = errorMessage(error)) }
            } finally { mutableState.update { it.copy(busy = null) } }
            reload(clearError = false)
        }
    }

    fun export(uri: Uri, fullBackup: Boolean = false) {
        if (!state.value.ready || state.value.busy != null) return
        val accounts = profiles.map { it.account }
        viewModelScope.launch {
            mutableState.update { it.copy(busy = UiText(R.string.text_exporting), error = null, message = null) }
            try {
                withContext(Dispatchers.IO) {
                    val content = if (fullBackup) backups.snapshot().encode() else AccountJson.encode(accounts.map { it.copy(eventEdits = emptyMap()) }).toByteArray(Charsets.UTF_8)
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(content) }
                        ?: throw ImportException(UiText(R.string.text_cannot_write_to_this_location_choose_another_folder))
                }
                mutableState.update { it.copy(message = if (fullBackup) UiText(R.string.backup_created) else UiText(R.string.text_exported_all_accounts, accounts.size)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = UiText(R.string.text_export_failed, errorMessage(error))) }
            } finally { mutableState.update { it.copy(busy = null) } }
        }
    }

    internal fun saveLlm(config: LlmConfig, onSaved: () -> Unit) {
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { LlmStore(getApplication()).save(config) }; onSaved(); reload()
                mutableState.update { it.copy(message = UiText(R.string.llm_saved)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = UiText(if (error is IllegalArgumentException) R.string.llm_config_invalid else R.string.ai_error_storage)) }
            }
        }
    }
    fun stopLlm() {
        if (llmJob?.isActive != true) return
        val generation = ++llmGeneration
        llmJob?.cancel(); llmJob = null
        mutableState.update { it.copy(llmProgress = null, llmReport = it.llmReport?.let { report ->
            report.copy(status = AiRunStatus.STOPPED, remaining = report.total - report.completed,
                durationMs = System.currentTimeMillis() - report.startedAt)
        }) }
        viewModelScope.launch { try { persistLlmReport(generation) } catch (_: java.io.IOException) { } }
        reload()
    }
    private suspend fun persistLlmReport(generation: Int) = withContext(Dispatchers.IO) {
        reportMutex.withLock {
            if (generation == llmGeneration) mutableState.value.llmReport?.let { LlmStore(getApplication()).saveReport(it) }
        }
    }
    private fun updateLlmReport(generation: Int, update: (AiRunReport) -> AiRunReport) {
        if (generation == llmGeneration) mutableState.update { state -> state.copy(llmReport = state.llmReport?.let(update)) }
    }
    internal fun runLlm(config: LlmConfig, force: Boolean = false) {
        if (!config.configured || llmJob?.isActive == true || !state.value.ready) return
        val generation = ++llmGeneration
        val accounts = profiles.map { it.account }
        llmJob = viewModelScope.launch {
            try {
                mutableState.update { it.copy(llmProgress = UiText(R.string.ai_preparing), error = null, message = null,
                    llmReport = AiRunReport(model = config.model, endpoint = config.baseUrl)) }
                val store = LlmStore(getApplication())
                val venue = withContext(Dispatchers.IO) {
                    config.endpoint()
                    val maps = MapPackageStore(getApplication()); requireNotNull(maps.selected()).let { selected -> VenueMap.load { name -> maps.read(selected, name) } }
                }
                val calendar = withContext(Dispatchers.IO) { LlmCalendar.forVenue(venue,
                    MapPackageStore(getApplication()).maps().associate { it.manifest.event to it.manifest.dates }) }
                val rules = recognitionData()
                val eligible = withContext(Dispatchers.Default) { accounts.map { AccountProfile.create(it, rules) }.filter { LlmAssist.needsHelp(it, venue) } }
                val pending = withContext(Dispatchers.IO) { eligible.filter { force || store.cached(it, config, venue) == null } }
                updateLlmReport(generation) { it.copy(event = venue.event, total = pending.size, remaining = pending.size, cached = eligible.size - pending.size) }
                persistLlmReport(generation)
                val byKey = pending.associateBy { it.account.key }
                val inputs = withContext(Dispatchers.Default) { LlmBatch.prepare(pending.map { it.account }, calendar) }
                val result = LlmBatchRunner(venue,
                    { batch ->
                        updateLlmReport(generation) { it.copy(requests = it.requests + 1) }
                        persistLlmReport(generation)
                        requestLlmBatch(config, batch, venue) { response ->
                            updateLlmReport(generation) { it.received(response) }
                            try { persistLlmReport(generation) } catch (_: java.io.IOException) { throw LlmFailure(LlmProblem.STORAGE) }
                        }
                    },
                    { input, json ->
                        val row = withContext(Dispatchers.IO) {
                            ensureActive()
                            val profile = byKey.getValue(input.account.key)
                            val clues = LlmAssist.validate(json, input.account, venue, input.calendar)
                            val merged = LlmAssist.merge(profile, venue, json, input.calendar)
                            val outcome = when {
                                input.truncated -> AiOutcome.INCOMPLETE
                                clues.isEmpty() -> AiOutcome.NO_MATCH
                                store.manuallyEdited(profile, venue) -> AiOutcome.PROTECTED
                                merged.clues.any { it !in profile.clues } -> AiOutcome.ADDED
                                venueProfiles(listOf(profile), venue).single().clues.any { existing ->
                                    existing.context == ClueContext.DECLARED && clues.any { it.booth == existing.booth || it.booth?.let { address -> venue.sameAddress(existing.booth, address, existing.day ?: it.day) } == true }
                                } -> AiOutcome.EXISTING
                                else -> AiOutcome.PROTECTED
                            }
                            store.put(profile, config, venue, json)
                            AiResultRow(input.account.key, input.account.title.take(160), outcome,
                                clues.map { AiPlace(it.booth ?: it.event, it.day) }.distinct())
                        }
                        updateLlmReport(generation) {
                            val completed = it.completed + if (input.truncated) 0 else 1
                            it.copy(rows = it.rows + row, completed = completed, remaining = it.total - completed)
                        }
                    },
                    { progress ->
                        mutableState.update { it.copy(llmProgress = if (progress.retrySeconds != null)
                            UiText(R.string.ai_retrying, progress.retrySeconds) else UiText(R.string.ai_batch_progress, progress.processed, progress.total, progress.batchSize)) }
                        persistLlmReport(generation)
                    },
                    onRejected = { input -> updateLlmReport(generation) { it.copy(rows = it.rows + AiResultRow(input.account.key, input.account.title.take(160), AiOutcome.REJECTED)) } }
                ).run(inputs)
                updateLlmReport(generation) { it.copy(completed = result.completed, remaining = result.remaining,
                    status = if (result.failure == null) AiRunStatus.FINISHED else if (result.completed > 0) AiRunStatus.PARTIAL else AiRunStatus.FAILED,
                    problem = result.failure?.problem?.name, httpStatus = result.failure?.status, durationMs = System.currentTimeMillis() - it.startedAt) }
                persistLlmReport(generation)
                if (result.failure != null) mutableState.update { it.copy(error = UiText(R.string.ai_incomplete, result.completed, result.remaining, llmError(result.failure))) }
                else mutableState.update { it.copy(message = if (inputs.isEmpty()) UiText(R.string.ai_nothing_pending) else UiText(R.string.ai_report_ready)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val failure = if (error is java.io.IOException) LlmFailure(LlmProblem.STORAGE) else LlmFailure.from(error)
                updateLlmReport(generation) { it.copy(status = if (it.completed > 0) AiRunStatus.PARTIAL else AiRunStatus.FAILED,
                    remaining = it.total - it.completed, problem = failure.problem.name, httpStatus = failure.status, durationMs = System.currentTimeMillis() - it.startedAt) }
                mutableState.update { it.copy(error = llmError(failure)) }
                try { persistLlmReport(generation) } catch (_: java.io.IOException) { }
            } finally {
                if (generation == llmGeneration) {
                    mutableState.update { it.copy(llmProgress = UiText(R.string.ai_applying)) }
                    try { reload(clearError = false)?.join() } finally {
                        if (generation == llmGeneration) {
                            llmJob = null
                            mutableState.update { it.copy(llmProgress = null) }
                        }
                    }
                }
            }
        }
    }

    fun setQuery(query: String) { saved["query"] = query; mutableState.update { it.copy(query = query) }; filterChanged() }
    fun setPlatform(platform: Platform?) { saved["platform"] = platform?.value; mutableState.update { it.copy(platform = platform) }; filterChanged() }
    fun setCluesOnly(value: Boolean) { saved["cluesOnly"] = value; mutableState.update { it.copy(cluesOnly = value) }; filterChanged() }
    fun dismissMessage() { mutableState.update { it.copy(error = null, message = null) } }
    fun reportOpenError() { mutableState.update { it.copy(error = UiText(R.string.text_no_app_can_open_this_profile)) } }
    private fun filterChanged() { search() }

    private fun search() {
        searchJob?.cancel()
        val options = state.value
        val input = profiles
        mutableState.update { it.copy(filtering = true) }
        searchJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                val terms = normalizeText(options.query).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
                input.filterIndexed { index, profile ->
                    if (index % 256 == 0) ensureActive()
                    (options.platform == null || profile.account.platform == options.platform) &&
                        (!options.cluesOnly || profile.clues.isNotEmpty()) && terms.all(profile.searchText::contains)
                }
            }
            mutableState.update { it.copy(filtered = result, filtering = false) }
        }
    }

    private fun protocolText(text: UiText) = Strings(ContextCompat.getContextForLanguage(getApplication<Application>())).resolve(text)

    private fun errorMessage(error: Exception): UiText = if (error is ImportException) error.text else UiText(R.string.text_cannot_read_or_write_the_file_check_the_file_and_available_storag)
}

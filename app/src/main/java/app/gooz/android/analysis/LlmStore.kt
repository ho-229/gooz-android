package app.gooz.android.analysis

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import app.gooz.android.data.plannerPreferences
import app.gooz.android.map.*
import app.gooz.android.transfer.LanCrypto
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.json.JSONObject

internal class LlmStore(private val context: Context) {
    private companion object {
        val resultsLock = Any()
    }
    private val prefs = context.getSharedPreferences("llm-assist", 0)
    private val directory = File(context.filesDir, "llm-results")
    private val reportFile = AtomicFile(File(context.filesDir, "ai-last-run.json"))
    fun report(): AiRunReport? = runCatching {
        reportFile.openRead().use { AiRunReport.decode(it.bufferedReader().readText()) }
    }.getOrNull()?.let { if (it.status == AiRunStatus.RUNNING) it.copy(status = AiRunStatus.INTERRUPTED) else it }
    fun saveReport(report: AiRunReport) {
        val stream = reportFile.startWrite()
        try { stream.write(report.encode().encodeToByteArray()); reportFile.finishWrite(stream) }
        catch (error: Throwable) { reportFile.failWrite(stream); throw error }
    }
    fun manuallyEdited(profile: AccountProfile, venue: VenueMap): Boolean = runCatching {
        val json = JSONObject(context.plannerPreferences().getString("${venue.event}-booth-locations-by-day", "{}").orEmpty())
        json.has(profile.account.key)
    }.getOrDefault(false)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey("gooz-llm-key", null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("gooz-llm-key", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey()
        }
    }
    private fun crypt(value: String, encrypt: Boolean): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        if (encrypt) {
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
            return JSONObject().put("iv", LanCrypto.encode(cipher.iv)).put("data", LanCrypto.encode(cipher.doFinal(value.toByteArray()))).toString()
        }
        val json = JSONObject(value)
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, LanCrypto.decode(json.getString("iv"))))
        return cipher.doFinal(LanCrypto.decode(json.getString("data"))).toString(Charsets.UTF_8)
    }
    fun config() = LlmConfig(prefs.getString("url", "").orEmpty(),
        prefs.getString("key", null)?.let { runCatching { crypt(it, false) }.getOrDefault("") }.orEmpty(), prefs.getString("model", "").orEmpty())
    fun save(config: LlmConfig) {
        config.endpoint()
        check(prefs.edit().remove("enabled").putString("url", config.baseUrl.trim()).putString("model", config.model.trim())
            .putString("key", if (config.apiKey.isBlank()) null else crypt(config.apiKey, true)).commit())
    }
    private fun file(profile: AccountProfile, config: LlmConfig) = File(directory, LlmAssist.fingerprint(profile.account, config) + ".json")
    private fun editions(file: File): JSONObject = synchronized(resultsLock) {
        val text = try { AtomicFile(file).openRead().bufferedReader().use { it.readText() } }
        catch (_: java.io.FileNotFoundException) { return@synchronized JSONObject() }
        val entry = JSONObject(text)
        entry.optJSONObject("editions") ?: JSONObject().put(entry.getString("event"), entry)
    }
    fun cached(profile: AccountProfile, config: LlmConfig, venue: VenueMap): JSONObject? = runCatching {
        val json = editions(file(profile, config)).optJSONObject(venue.event)
        json?.takeIf { it.optString("eventDigest") == venue.eventDigest }?.getJSONObject("result")?.takeIf { it.optBoolean("complete", true) }
    }.getOrNull()
    fun put(profile: AccountProfile, config: LlmConfig, venue: VenueMap, result: JSONObject) = synchronized(resultsLock) {
        directory.mkdirs()
        val path = file(profile, config)
        val entries = try { editions(path) } catch (_: org.json.JSONException) { JSONObject() }
        entries.put(venue.event, JSONObject().put("eventDigest", venue.eventDigest).put("result", result))
        val file = AtomicFile(path)
        val stream = file.startWrite()
        try { stream.write(JSONObject().put("editions", entries).toString().toByteArray()); file.finishWrite(stream) }
        catch (error: Throwable) { file.failWrite(stream); throw error }
    }
    fun enrich(profiles: List<AccountProfile>): List<AccountProfile> {
        if (profiles.isEmpty()) return profiles
        val cachedFiles = directory.list().orEmpty().toSet()
        if (cachedFiles.isEmpty()) return profiles
        val config = config()
        val maps = MapPackageStore(context)
        val packages = maps.maps().associateBy { it.manifest.event }
        val dates = packages.mapValues { it.value.manifest.dates }
        val venues = mutableMapOf<String, Pair<VenueMap, LlmCalendar>>()
        return profiles.map { profile ->
            val result = file(profile, config)
            if (result.name !in cachedFiles) return@map profile
            val entries = runCatching { editions(result) }.getOrNull() ?: return@map profile
            var enriched = profile
            for (event in entries.keys()) {
                val pack = packages[event] ?: continue
                val json = entries.optJSONObject(event) ?: continue
                if (json.optString("eventDigest") != pack.manifest.files["event.json"]) continue
                val (venue, calendar) = venues.getOrPut(pack.key) {
                    val venue = VenueMap.load { name -> maps.read(pack, name) }
                    venue to LlmCalendar.forVenue(venue, dates)
                }
                enriched = runCatching { LlmAssist.merge(enriched, venue, json.getJSONObject("result"), calendar) }.getOrDefault(enriched)
            }
            enriched
        }
    }
}

package app.gooz.android.ui

import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.data.Account
import app.gooz.android.transfer.*
import app.gooz.android.network.HttpFailure
import kotlinx.coroutines.*
import java.util.UUID

@Composable internal fun LanSendDialog(accounts: List<Account>, onClose: () -> Unit) {
    val context = LocalContext.current; val strings = rememberStrings(); val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("lan-outgoing", 0) }
    val client = remember { prefs.getString("client", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("client", it).apply() } }
    var address by remember { mutableStateOf(prefs.getString("address", "").orEmpty()) }
    var code by remember { mutableStateOf("") }
    var peers by remember { mutableStateOf(emptyList<LanPeer>()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(Build.VERSION.SDK_INT < 37 || context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) permission.launch("android.permission.ACCESS_LOCAL_NETWORK") }
    val close = { job?.cancel(); onClose() }
    fun failure(error: Exception) {
        SystemNotice.show(context, strings[if (error is HttpFailure && error.status == 401) R.string.lan_pair_again else R.string.lan_send_failed])
    }
    fun discover() {
        job = scope.launch {
            progress = strings[R.string.lan_searching]
            try {
                val local = withContext(Dispatchers.IO) { localWifiAddress(context)?.hostAddress } ?: error("network")
                peers = LanClient.discover(local, address.takeIf { it.isNotBlank() })
                progress = strings[if (peers.isEmpty()) R.string.lan_no_devices else R.string.lan_choose_device]
            } catch (error: Exception) { if (error is CancellationException) throw error; failure(error); progress = "" }
            finally { job = null }
        }
    }
    fun send() {
        job = scope.launch {
            progress = strings[R.string.lan_sending]
            try {
                val peer = withContext(Dispatchers.IO) { LanClient.hello(address) }
                val pair = withContext(Dispatchers.IO) {
                    if (code.isBlank() && prefs.getString("device", null) == peer.id) OutgoingPair(peer.id, LanCrypto.decode(prefs.getString("secret", "").orEmpty()))
                    else LanClient.pair(peer, client, code)
                }
                ensureActive()
                prefs.edit().putString("address", peer.address).putString("device", peer.id).putString("secret", LanCrypto.encode(pair.secret)).apply()
                val id = UUID.randomUUID().toString()
                withContext(Dispatchers.IO) { LanClient.send(peer, client, pair, accounts, id) }
                progress = strings[R.string.lan_waiting]
                var status = "pending"
                withTimeout(600000) {
                    while (status == "pending") { delay(1500); status = withContext(Dispatchers.IO) { LanClient.status(peer, client, pair, id) } }
                }
                require(status in setOf("saved", "cancelled"))
                SystemNotice.show(context, strings[if (status == "saved") R.string.lan_sent else R.string.lan_cancelled]); onClose()
            } catch (error: Exception) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                failure(error); progress = ""
            } finally { job = null }
        }
    }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row { Text(strings[R.string.lan_send], Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); AppIconButton(close) { AppIcon(AppIcon.X) } }
                Text(strings[R.string.lan_send_hint], style = MaterialTheme.typography.bodyMedium)
                AppButton(::discover, Modifier.fillMaxWidth(), allowed && job == null) { Text(strings[R.string.lan_find]) }
                peers.forEach { peer -> AppTextButton({ address = peer.address }, Modifier.fillMaxWidth()) { Text("${peer.name} · ${peer.address}") } }
                OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("lan-send-address"), label = { Text(strings[R.string.lan_address]) }, singleLine = true, enabled = job == null, shape = MaterialTheme.shapes.medium)
                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(8) }, Modifier.fillMaxWidth().testTag("lan-send-code"), label = { Text(strings[R.string.text_first_time_pairing_code]) }, singleLine = true, enabled = job == null, shape = MaterialTheme.shapes.medium)
                if (progress.isNotBlank()) Text(progress, style = MaterialTheme.typography.bodySmall)
                if (!allowed) AppTextButton({ permission.launch("android.permission.ACCESS_LOCAL_NETWORK") }) { Text(strings[R.string.lan_permission]) }
                AppButton(::send, Modifier.fillMaxWidth().testTag("lan-send"), allowed && job == null && runCatching { LanClient.address(address) }.isSuccess) { Text(strings[R.string.lan_send]) }
            }
        }
    }
}

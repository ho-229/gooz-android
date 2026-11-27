package app.gooz.android.ui

import app.gooz.android.R
import app.gooz.android.BuildConfig
import app.gooz.android.i18n.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsPanel(enabled: Boolean, accountCount: Int, onBack: () -> Unit,
    onImport: () -> Unit, onExport: () -> Unit, onReceive: () -> Unit, onForgetDevice: () -> Unit, onMapsChanged: () -> Unit = {}, ai: AiSettings? = null, onSend: (() -> Unit)? = null, onBackup: (() -> Unit)? = null, onRestore: (() -> Unit)? = null, initialPage: String = "home") {
    val strings = rememberStrings()
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(initialPage) }
    fun parent(target: String) = when (target) { "ai-api", "ai-booth" -> "ai"; else -> "home" }
    val back = { if (page == "home") onBack() else page = parent(page) }
    val uri = LocalUriHandler.current
    val pages = rememberSaveableStateHolder()
    BackHandler(onBack = back)
    Surface(Modifier.fillMaxSize().testTag("settings-page"), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(page, modifier = Modifier.fillMaxSize(), label = "settings-stack", transitionSpec = {
            (if (targetState == parent(initialState)) slideInHorizontally(tween(280)) { -it / 4 } togetherWith slideOutHorizontally(tween(280)) { it }
            else slideInHorizontally(tween(280)) { it } togetherWith slideOutHorizontally(tween(280)) { -it / 4 }).apply {
                targetContentZIndex = if (targetState == parent(initialState)) -1f else 1f
            }
        }) { currentPage ->
        pages.SaveableStateProvider(currentPage) {
        val maps = if (currentPage == "maps") rememberMapLibrary(onMapsChanged) else null
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(back) { AppIcon(AppIcon.ArrowLeft, strings[R.string.text_back]) }
                Text(when (currentPage) { "ai" -> strings[R.string.llm_title]; "ai-api" -> strings[R.string.ai_api_title]; "ai-booth" -> strings[R.string.ai_booth_title]; "maps" -> strings[R.string.text_maps]; "data" -> strings[R.string.text_your_data]; "language" -> strings[R.string.text_language]; "about" -> strings[R.string.text_about_317]; else -> strings[R.string.text_settings] },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (maps != null) {
                    AppTextButton(maps.importFile, Modifier.testTag("map-package-import"), enabled = maps.maps != null && !maps.busy) {
                        if (maps.busy) CircularProgressIndicator(Modifier.size(24.dp).padding(3.dp), strokeWidth = 2.dp)
                        else AppIcon(AppIcon.Plus)
                        Spacer(Modifier.width(8.dp))
                        Text(strings[R.string.map_import_package])
                    }
                }
            }
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (currentPage) {
                    "home" -> SettingsGroup {
                        SettingsAction(strings[R.string.text_maps], strings[R.string.text_offline_maps_and_sources], AppIcon.Map, true, { page = "maps" }, "settings-maps")
                        SettingsDivider()
                        SettingsAction(strings[R.string.text_your_data], strings[R.string.text_following_backups_and_computer_pairing], AppIcon.Users, true, { page = "data" }, "settings-data")
                        SettingsDivider()
                        if (ai != null) { SettingsAction(strings[R.string.llm_title], "", AppIcon.Star, true, { page = "ai" }, "settings-ai"); SettingsDivider() }
                        SettingsAction(strings[R.string.text_language], AppLanguage.supported.values.joinToString(" · "), AppIcon.Languages, true, { page = "language" }, "settings-language")
                        SettingsDivider()
                        SettingsAction(strings[R.string.text_about_317], BuildConfig.VERSION_NAME, AppIcon.Info, true, { page = "about" }, "settings-about")
                    }
                    "ai" -> ai?.let { AiToolsPanel(it, { page = "ai-api" }, { page = "ai-booth" }) }
                    "ai-api" -> ai?.let { AiApiSettingsPanel(it.config, it.progress != null) { config -> it.onSave(config) { page = "ai" } } }
                    "ai-booth" -> ai?.let { AiBoothToolPanel(it) }
                    "maps" -> maps?.let { MapManagementPanel(it) }
                    "data" -> {
                        Text(strings[R.string.text_followed_accounts, accountCount], style = MaterialTheme.typography.titleMedium)
                        SettingsGroup {
                            SettingsAction(strings[R.string.lan_receive_following], strings[R.string.lan_receive_summary], AppIcon.Download, enabled, onReceive)
                            if (onSend != null) {
                                SettingsDivider()
                                SettingsAction(strings[R.string.lan_send], strings[R.string.lan_send_summary], AppIcon.Upload, enabled && accountCount > 0, onSend)
                            }
                            SettingsDivider()
                            SettingsAction(strings[R.string.text_forget_computer], strings[R.string.text_enter_the_pairing_code_again_for_the_next_transfer], AppIcon.Monitor, enabled, onForgetDevice)
                        }
                        SettingsGroup {
                            SettingsAction(strings[R.string.text_import_json], "", AppIcon.Upload, enabled, onImport)
                            SettingsDivider()
                            SettingsAction(strings[R.string.text_export_json], "", AppIcon.Download, enabled && accountCount > 0, onExport)
                        }
                        if (onBackup != null && onRestore != null) {
                            Text(strings[R.string.user_backup_heading], style = MaterialTheme.typography.titleMedium)
                            SettingsGroup {
                                SettingsAction(strings[R.string.backup_create], strings[R.string.backup_contents], AppIcon.Download, enabled, onBackup)
                                SettingsDivider()
                                SettingsAction(strings[R.string.backup_restore], strings[R.string.backup_restore_summary], AppIcon.Upload, enabled, onRestore)
                            }
                        }
                    }
                    "language" -> {
                        var selected by remember { mutableStateOf(AppLanguage.pending(context) ?: AppLanguage.active()) }
                        val active = AppLanguage.active()
                        Text(strings[R.string.language_restart_hint], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SettingsGroup {
                            Column(Modifier.selectableGroup()) {
                                (listOf("" to strings[R.string.text_system_default]) + AppLanguage.supported.toList()).forEachIndexed { index, (tag, label) ->
                                    if (index > 0) SettingsDivider(16.dp)
                                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(MaterialTheme.shapes.medium)
                                        .selectable(selected = tag == selected, role = Role.RadioButton) {
                                            selected = tag
                                            AppLanguage.select(context, tag)
                                        }.testTag("language-${tag.ifEmpty { "system" }}").padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected == tag) FontWeight.SemiBold else FontWeight.Normal)
                                        if (tag == selected) AppIcon(AppIcon.Check)
                                    }
                                }
                            }
                        }
                        if (selected != active) {
                        AppButton({ AppLanguage.applyPending(context) }, Modifier.fillMaxWidth().testTag("language-restart"), enabled) {
                            Text(strings[R.string.language_restart_apply])
                        }
                        }
                    }
                    "about" -> {
                        SettingsInfo("gooz", BuildConfig.VERSION_NAME, strings[R.string.text_follow_artists_and_plan_your_convention_route])
                        SettingsAction("ARCore", strings[R.string.pos_ar_privacy], AppIcon.Info, true, { uri.openUri("https://policies.google.com/privacy") })
                        Text(strings[R.string.text_open_source_and_map_licences], Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge)
                        SettingsGroup {
                            SettingsAction("OpenStreetMap", "© OpenStreetMap contributors · ODbL", AppIcon.Map, true, { uri.openUri("https://www.openstreetmap.org/copyright") })
                            SettingsDivider()
                            SettingsAction("OpenMapTiles · OpenFreeMap", strings[R.string.text_public_vector_data_and_positron_style], AppIcon.Map, true, { uri.openUri("https://openmaptiles.org/") })
                            SettingsDivider()
                            SettingsAction("MapLibre Native", "BSD-2-Clause", AppIcon.Map, true, { uri.openUri("https://github.com/maplibre/maplibre-native/blob/main/LICENSE.md") })
                            SettingsDivider()
                            SettingsAction("Lucide", "ISC", AppIcon.Info, true, { uri.openUri("https://lucide.dev/license") })
                        }
                    }
                }
            }
            }
        }
        }
    }
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(4.dp), content = content)
    }
}

@Composable
private fun SettingsInfo(title: String, subtitle: String?, description: String) {
    SettingsGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsDivider(start: androidx.compose.ui.unit.Dp = 68.dp) {
    HorizontalDivider(Modifier.padding(start = start, end = 16.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingsAction(title: String, description: String, icon: AppIcon, enabled: Boolean, onClick: () -> Unit, tag: String = "") {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .testTag(tag).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            AppIcon(icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f))
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppIcon(AppIcon.ChevronRight, modifier = Modifier.size(20.dp))
    }
}

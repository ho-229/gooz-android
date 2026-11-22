package app.gooz.android.map.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppIconButton
import kotlinx.coroutines.launch

/** A stable map surface behind a swipeable bottom drawer or a landscape side drawer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapDrawerLayout(expandKey: String, live: Boolean = false, tourNavigation: Boolean = false, inspecting: Boolean = false, active: Boolean = true, actionHeight: Dp = 0.dp, header: @Composable (Boolean) -> Unit,
    map: @Composable (Dp, Dp, Boolean) -> Unit, content: @Composable (Modifier, Boolean) -> Unit) {
    val strings = rememberStrings()
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val landscape = maxWidth >= 600.dp && maxWidth > maxHeight
        if (landscape) {
            // A landscape IME can leave less height than the title and tabs.
            // Keep the focused content scrollable until the keyboard closes.
            val compact = maxHeight < 200.dp
            var open by remember { mutableStateOf(true) }
            LaunchedEffect(expandKey) { if (expandKey.isNotEmpty()) open = true }
            map(0.dp, if (open) 360.dp else 0.dp, false)
            Surface(Modifier.align(Alignment.TopStart).padding(8.dp).width(if (open) 344.dp else 56.dp).testTag("map-side-drawer")
                .then(if (open) Modifier.fillMaxHeight() else Modifier), shape = MaterialTheme.shapes.large, shadowElevation = 4.dp) {
                Column {
                    if (!compact || !open) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        AppIconButton({ open = !open }, Modifier.testTag("drawer-toggle")) {
                            AppIcon(if (open) AppIcon.ChevronLeft else AppIcon.ChevronRight, if (open) strings[R.string.text_collapse_panel] else strings[R.string.text_expand_panel])
                        }
                    }
                    if (open) {
                        header(compact)
                        content(Modifier.weight(1f).fillMaxWidth(), open)
                    }
                }
            }
        } else {
            val state = rememberBottomSheetScaffoldState()
            val scope = rememberCoroutineScope()
            LaunchedEffect(expandKey, live, inspecting) {
                if (inspecting) state.bottomSheetState.expand()
                else if (live) state.bottomSheetState.partialExpand()
                else if (expandKey.isNotEmpty()) state.bottomSheetState.expand()
            }
            BackHandler(active && !inspecting && state.bottomSheetState.currentValue == SheetValue.Expanded) { scope.launch { state.bottomSheetState.partialExpand() } }
            val height = maxHeight * .78f
            // 20dp grip + 56dp tabs + 8dp breathing room. No page header peeks out.
            val basePeek = if (live && tourNavigation) 332.dp.coerceAtMost(maxHeight * .52f) else if (live) 210.dp.coerceAtMost(maxHeight * .42f) else 84.dp
            val peek = (basePeek + actionHeight).coerceAtMost(height)
            BottomSheetScaffold(scaffoldState = state, sheetPeekHeight = peek, sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                sheetDragHandle = null, sheetContent = {
                    Box(Modifier.fillMaxWidth().height(height).testTag("map-drawer")) {
                        val expanded = state.bottomSheetState.currentValue == SheetValue.Expanded
                        Column(Modifier.fillMaxWidth().height(if (live && tourNavigation && !expanded) peek else height)) {
                        Box(Modifier.fillMaxWidth().height(20.dp).testTag("drawer-toggle")
                            .semantics {
                                contentDescription = if (expanded) strings[R.string.text_collapse_panel] else strings[R.string.text_expand_panel]
                                stateDescription = if (expanded) strings[R.string.text_expanded] else strings[R.string.text_collapsed]
                            }.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) { scope.launch {
                            if (state.bottomSheetState.currentValue == SheetValue.Expanded) state.bottomSheetState.partialExpand() else state.bottomSheetState.expand()
                        } }, contentAlignment = Alignment.Center) {
                            Box(Modifier.width(28.dp).height(2.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                        }
                        header(false)
                        Spacer(Modifier.height(8.dp))
                        content(Modifier.weight(1f).fillMaxWidth(), expanded)
                        }
                    }
                }) { map(if (state.bottomSheetState.currentValue == SheetValue.Expanded) height else peek, 0.dp, state.bottomSheetState.currentValue == SheetValue.Expanded) }
        }
    }
}

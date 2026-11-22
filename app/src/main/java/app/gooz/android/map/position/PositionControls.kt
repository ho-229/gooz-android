package app.gooz.android.map.position

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.ui.*

@Composable
internal fun rememberStartPositioning(state: PositionState): () -> Unit {
    val context = LocalContext.current
    val strings = rememberStrings()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) state.select(PositionMode.DEVICE)
        else SystemNotice.show(context, strings[R.string.pos_permission])
    }
    return {
        if (state.mode == PositionMode.OFF && state.fix == null) {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                state.select(PositionMode.DEVICE)
            else permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
}

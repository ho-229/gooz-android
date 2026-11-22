package app.gooz.android.data

import android.content.Context
import android.content.SharedPreferences

internal fun Context.plannerPreferences(): SharedPreferences =
    getSharedPreferences("tour-plans-v1", Context.MODE_PRIVATE)

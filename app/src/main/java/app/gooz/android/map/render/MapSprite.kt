package app.gooz.android.map.render

import android.graphics.Bitmap
import android.util.DisplayMetrics

/** Map sprites are drawn at 2x. Never inherit the device density: MapLibre uses
 * bitmap density as its pixel ratio, which otherwise shrinks the same drawing
 * to different dp sizes on different phones. */
internal fun mapBitmap(width: Int, height: Int): Bitmap =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { density = DisplayMetrics.DENSITY_XHIGH }

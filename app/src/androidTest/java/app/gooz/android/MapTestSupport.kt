package app.gooz.android

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.test.platform.app.InstrumentationRegistry

internal fun hasReadyMap() = hasTestTag("venue-map") and
    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.text_map_ready))

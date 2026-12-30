package com.messages.app.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

class FabClearanceTest {
    @Test
    fun lastRowClearsMeasuredOverlaysIncludingLargeTextAndNavigationInsets() {
        for (dock in listOf(72.dp, 104.dp, 148.dp)) {
            for (compose in listOf(48.dp, 76.dp, 112.dp)) {
                val clearance = inboxBottomPadding(dock, compose) - dock - compose
                assertTrue("No breathing room above measured FAB", clearance >= 16.dp)
            }
        }
    }
}

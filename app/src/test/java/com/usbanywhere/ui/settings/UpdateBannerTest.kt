package com.usbanywhere.ui.settings

import com.usbanywhere.update.UpdateCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateBannerTest {
    private val info = UpdateCheckResult(updateAvailable = true, currentVersion = "4.0.0", latestVersion = "4.0.1")

    @Test
    fun offersTheUpdateWhenAvailableAndAfterAFailedDownload() {
        assertEquals(info, updateOfferedByBanner(UpdateUiState.Available(info)))
        assertEquals(info, updateOfferedByBanner(UpdateUiState.Error("timeout", info)))
    }

    @Test
    fun offersNothingWhenThereIsNothingToInstall() {
        assertNull(updateOfferedByBanner(UpdateUiState.Idle))
        assertNull(updateOfferedByBanner(UpdateUiState.Downloading(40)))
        assertNull(updateOfferedByBanner(UpdateUiState.Error("no network while checking")))
    }
}

package net.alummahnow.feature.viewer

import app.cash.turbine.test
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.feature.viewer.privacy.PrivacyViewModel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PrivacyViewModelTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private val day = LocalDate.of(2026, 12, 15)

    @Test
    fun `the export is fetched, then saved where the person picks, under the web's name`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PrivacyViewModel(repo) { day }
        var written = ""
        vm.saveAs.test {
            vm.export()
            assertEquals("al-ummah-now-data-2026-12-15.json", awaitItem())
        }
        assertTrue(vm.state.value.exporting)
        vm.notices.test {
            vm.saveExport { written = it }
            assertEquals(ViewerNotice.Plain(R.string.viewer_privacy_export_ready), awaitItem())
        }
        assertEquals("""{"profile":{"id":"u-salma"}}""", written)
        assertFalse(vm.state.value.exporting)
    }

    @Test
    fun `no place picked drops the export`() = runTest {
        val vm = PrivacyViewModel(FakeViewerRepository()) { day }
        vm.export()
        vm.exportCancelled()
        assertFalse(vm.state.value.exporting)
        var written = false
        vm.saveExport { written = true }
        assertFalse(written)
    }

    @Test
    fun `a failed export says so`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PrivacyViewModel(repo) { day }
        repo.failNext = CoreError.Network(IOException("offline"))
        vm.notices.test {
            vm.export()
            assertEquals(ViewerNotice.Plain(R.string.viewer_privacy_export_failed), awaitItem())
        }
        assertFalse(vm.state.value.exporting)
    }

    @Test
    fun `erasing follows the resume tokens until complete`() = runTest {
        val repo = FakeViewerRepository().apply { erasePasses = 3 }
        val vm = PrivacyViewModel(repo) { day }
        vm.erase()
        assertEquals(listOf("erase:", "erase:r2", "erase:r1"), repo.calls)
        assertTrue(vm.state.value.erased)
        assertFalse(vm.state.value.eraseFailed)
    }

    @Test
    fun `a failed erase can be tried again`() = runTest {
        val repo = FakeViewerRepository()
        val vm = PrivacyViewModel(repo) { day }
        repo.failNext = CoreError.Network(IOException("offline"))
        vm.erase()
        assertTrue(vm.state.value.eraseFailed)
        assertFalse(vm.state.value.erased)
        vm.erase()
        assertTrue(vm.state.value.erased)
    }

    @Test
    fun `either language's confirm word is accepted`() {
        assertTrue(PrivacyViewModel.confirmMatches(" delete ", "DELETE"))
        assertTrue(PrivacyViewModel.confirmMatches("حذف", "DELETE"))
        assertTrue(PrivacyViewModel.confirmMatches("DELETE", "حذف"))
        assertFalse(PrivacyViewModel.confirmMatches("del", "DELETE"))
    }
}

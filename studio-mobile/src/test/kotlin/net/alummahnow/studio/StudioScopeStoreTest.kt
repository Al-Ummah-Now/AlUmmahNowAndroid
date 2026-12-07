package net.alummahnow.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StudioScopeStoreTest {
    @get:Rule val compose = createComposeRule()

    private class TrackedViewModel(val id: String) : ViewModel() {
        var cleared = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    @Test
    fun `switching scope key or leaving composition clears the previous ViewModelStore`() {
        val store = StudioScopeStore()
        var activeKey by mutableStateOf<String?>("u1:c1")
        var currentVm: TrackedViewModel? = null

        compose.setContent {
            val key = activeKey
            if (key != null) {
                val owner = rememberRetainedScopeOwner(store, "channel", key, isChangingConfigurations = { false })
                currentVm = viewModel(viewModelStoreOwner = owner, key = "vm-$key") { TrackedViewModel(key) }
            }
        }

        val firstVm = requireNotNull(currentVm)
        assertEquals("u1:c1", firstVm.id)
        assertFalse(firstVm.cleared)

        // Switching channel clears the old scope's ViewModelStore immediately.
        activeKey = "u1:c2"
        compose.waitForIdle()
        val secondVm = requireNotNull(currentVm)
        assertTrue(firstVm.cleared)
        assertNotSame(firstVm, secondVm)
        assertEquals("u1:c2", secondVm.id)
        assertFalse(secondVm.cleared)

        // Leaving composition permanently (e.g. sign-out or closing editor) clears the current scope.
        activeKey = null
        compose.waitForIdle()
        assertTrue(secondVm.cleared)
    }

    @Test
    fun `leaving composition during a configuration change retains the same ViewModel without clearing it`() {
        val hostStore = ViewModelStore()
        val store = StudioScopeStore()
        hostStore.putForTest(store)
        var attached by mutableStateOf(true)
        var changingConfig = false
        val observed = mutableListOf<TrackedViewModel>()

        compose.setContent {
            if (attached) {
                val owner = rememberRetainedScopeOwner(store, "channel", "u1:c1", isChangingConfigurations = { changingConfig })
                val vm: TrackedViewModel = viewModel(viewModelStoreOwner = owner, key = "vm-u1:c1") { TrackedViewModel("u1:c1") }
                observed += vm
            }
        }

        val beforeRotation = observed.last()
        assertFalse(beforeRotation.cleared)

        // Simulate Activity recreation due to configuration change (rotation / dark mode / locale).
        changingConfig = true
        attached = false
        compose.waitForIdle()
        assertFalse(beforeRotation.cleared)

        changingConfig = false
        attached = true
        compose.waitForIdle()
        val afterRotation = observed.last()
        assertSame(beforeRotation, afterRotation)
        assertFalse(afterRotation.cleared)

        // When the Activity actually finishes, StudioScopeStore.onCleared() clears all retained scopes.
        hostStore.clear()
        assertTrue(afterRotation.cleared)
    }

    private fun ViewModelStore.putForTest(vm: StudioScopeStore) {
        val provider = androidx.lifecycle.ViewModelProvider(
            this,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = vm as T
            }
        )
        provider[StudioScopeStore::class.java]
    }
}

package net.alummahnow.feature.viewer

import app.cash.turbine.test
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.viewer.LocalText
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.feature.viewer.profile.EditLanguage
import net.alummahnow.feature.viewer.profile.ProfileDraft
import net.alummahnow.feature.viewer.profile.ProfileField
import net.alummahnow.feature.viewer.profile.ProfileViewModel
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun vm(repo: FakeViewerRepository, language: EditLanguage = EditLanguage.EN) = ProfileViewModel(repo, "Europe/London", language)

    @Test
    fun `loads the profile into a draft in both languages, nothing to save yet`() = runTest {
        val vm = vm(FakeViewerRepository())
        val state = vm.state.value
        assertEquals("Salma", state.draft?.value(ProfileField.FIRST_NAME, EditLanguage.EN))
        assertEquals("سلمى", state.draft?.value(ProfileField.FIRST_NAME, EditLanguage.AR))
        assertEquals("Asia/Amman", state.draft?.timezone)
        assertFalse(state.canSave)
    }

    @Test
    fun `a profile without a timezone takes the device's`() = runTest {
        val repo = FakeViewerRepository().apply { profileState = profileState.copy(timezone = null) }
        assertEquals("Europe/London", vm(repo).state.value.draft?.timezone)
    }

    @Test
    fun `edits go to the language being edited and are marked until saved`() = runTest {
        val repo = FakeViewerRepository()
        val vm = vm(repo)
        vm.setLanguage(EditLanguage.AR)
        vm.edit(ProfileField.FIRST_NAME, "سَلمى")
        assertTrue(vm.state.value.changed(ProfileField.FIRST_NAME))
        assertFalse(vm.state.value.changed(ProfileField.FIRST_NAME, EditLanguage.EN))
        assertTrue(vm.state.value.canSave)
        vm.notices.test {
            vm.save()
            assertEquals(ViewerNotice.Plain(R.string.viewer_profile_saved), awaitItem())
        }
        assertEquals("profile:Salma/سَلمى:Recitations and khutbahs I come back to.:Asia/Amman", repo.calls.single())
        assertFalse(vm.state.value.canSave)
        assertTrue(vm.state.value.justSaved)
    }

    @Test
    fun `a new timezone can be saved on its own`() = runTest {
        val repo = FakeViewerRepository()
        val vm = vm(repo)
        vm.setTimezone("Africa/Cairo")
        assertTrue(vm.state.value.timezoneChanged)
        vm.save()
        assertEquals("Africa/Cairo", repo.profileState.timezone)
    }

    @Test
    fun `a failed save keeps the edits`() = runTest {
        val repo = FakeViewerRepository()
        val vm = vm(repo)
        vm.edit(ProfileField.BIO, "New bio")
        repo.failNext = CoreError.Network(IOException("offline"))
        vm.notices.test {
            vm.save()
            assertEquals(ViewerNotice.Plain(R.string.viewer_error_network), awaitItem())
        }
        assertEquals("New bio", vm.state.value.draft?.value(ProfileField.BIO, EditLanguage.EN))
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun `uploading and removing pictures keeps unsaved text`() = runTest {
        val repo = FakeViewerRepository()
        val vm = vm(repo)
        vm.edit(ProfileField.LAST_NAME, "Haddad-Saleh")
        vm.savedProfile.test {
            vm.upload(ProfileImage.AVATAR, ByteArray(10))
            assertEquals("https://images.example.test/avatar.jpg", awaitItem().avatarUrl)
            vm.remove(ProfileImage.COVER)
            assertNull(awaitItem().coverUrl)
        }
        assertEquals(listOf("upload:avatar:image/jpeg", "remove:cover"), repo.calls)
        assertEquals("Haddad-Saleh", vm.state.value.draft?.value(ProfileField.LAST_NAME, EditLanguage.EN))
        assertNull(vm.state.value.busyImage)
    }

    @Test
    fun `a picture over the limit is not sent`() = runTest {
        val repo = FakeViewerRepository()
        val vm = vm(repo)
        vm.notices.test {
            vm.upload(ProfileImage.COVER, ByteArray(5 * 1024 * 1024 + 1))
            assertEquals(ViewerNotice.Plain(R.string.viewer_profile_image_too_big), awaitItem())
        }
        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun `a profile that does not load offers a retry`() = runTest {
        val repo = FakeViewerRepository().apply { failNext = CoreError.Network(IOException("offline")) }
        val vm = vm(repo)
        assertTrue(vm.state.value.failed)
        vm.load()
        assertFalse(vm.state.value.failed)
        assertEquals("Salma", vm.state.value.draft?.value(ProfileField.FIRST_NAME, EditLanguage.EN))
    }

    @Test
    fun `the draft reads the web's localized fields`() {
        val profile = ViewerProfile("u", "S", null, null, null, null, null, null, bioText = LocalText("", "نبذة"))
        val draft = ProfileDraft.from(profile, "UTC")
        assertEquals("نبذة", draft.value(ProfileField.BIO, EditLanguage.AR))
        assertEquals("", draft.value(ProfileField.BIO, EditLanguage.EN))
        assertEquals("UTC", draft.timezone)
    }

    @Test
    fun `local text follows the web's englishOf and primaryText`() {
        assertEquals(LocalText("", "سلمى"), LocalText.of("سلمى", null, "سلمى"))
        assertEquals(LocalText("Salma", "سلمى"), LocalText.of("Salma", null, "سلمى"))
        assertEquals("سلمى", LocalText(" ", "سلمى").primary)
    }
}

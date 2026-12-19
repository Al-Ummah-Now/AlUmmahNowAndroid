package net.alummahnow.feature.passkey

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.auth.passkey.PasskeyApi
import net.alummahnow.core.bridge.auth.passkey.PasskeyError
import net.alummahnow.core.bridge.auth.passkey.PasskeyPlatformDetails
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.telemetry.TelemetryService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PasskeyViewModelTest {
    @Before fun setUp() {
        AunLog.enabled = false
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun problem(p: PasskeyProblem, diagnostic: String = "DifferentAccount") =
        PasskeyUiState.Problem(p, PasskeyDiagnostic(diagnostic))

    @Test fun `sign-in succeeds and reports the account`() {
        val session = FakeSession()
        val vm = PasskeyViewModel(session)
        var signedIn: String? = null
        vm.signIn(FakeAuthenticator()) { signedIn = it.userId }
        assertEquals("u1", signedIn)
        assertEquals(PasskeyUiState.Idle, vm.state.value)
    }

    @Test fun `cancel in the OS sheet is silent`() {
        val vm = PasskeyViewModel(FakeSession())
        val auth = FakeAuthenticator().apply { onSignIn = { throw PasskeyError.Cancelled() } }
        vm.signIn(auth)
        assertEquals(PasskeyUiState.Idle, vm.state.value)
        auth.onCreate = { throw PasskeyError.Cancelled() }
        vm.add(auth)
        assertEquals(PasskeyUiState.Idle, vm.state.value)
    }

    @Test fun `sign-in problems map to dialogs that offer the browser sign-in`() {
        val cases = listOf(
            PasskeyError.NoCredential() to PasskeyProblem.NO_PASSKEY,
            PasskeyError.Unsupported() to PasskeyProblem.SIGN_IN_UNSUPPORTED,
            PasskeyError.RateLimited(30) to PasskeyProblem.SIGN_IN_RATE_LIMITED,
            PasskeyError.Rejected("invalid_credential", 400) to PasskeyProblem.SIGN_IN_FAILED,
            PasskeyError.Failed() to PasskeyProblem.SIGN_IN_FAILED,
            CoreError.Network(java.io.IOException()) to PasskeyProblem.SIGN_IN_OFFLINE,
            CoreError.Unavailable("native passkeys") to PasskeyProblem.SIGN_IN_FAILED
        )
        cases.forEach { (error, expected) ->
            val session = FakeSession().apply { serverErrors += error }
            val vm = PasskeyViewModel(session)
            vm.signIn(FakeAuthenticator())
            assertEquals(error.javaClass.simpleName, expected, (vm.state.value as PasskeyUiState.Problem).problem)
            assertEquals(true, expected.offerOtherWay)
        }
    }

    @Test fun `add succeeds`() {
        val session = FakeSession(signedIn = true)
        val vm = PasskeyViewModel(session)
        vm.add(FakeAuthenticator())
        assertEquals(PasskeyUiState.Added, vm.state.value)
        assertEquals(1, session.added)
        vm.dismiss()
        assertEquals(PasskeyUiState.Idle, vm.state.value)
    }

    @Test fun `add answering feature_off hides Add a passkey for that account, with no dialog`() {
        val vm = PasskeyViewModel(FakeSession(signedIn = true).apply { serverErrors += PasskeyError.Rejected("feature_off", 404) })
        assertEquals(emptySet<String>(), vm.addHidden.value)
        vm.add(FakeAuthenticator())
        assertEquals(PasskeyUiState.Idle, vm.state.value)
        assertEquals(setOf("u1"), vm.addHidden.value)
    }

    @Test fun `other add refusals keep Add a passkey`() {
        val vm = PasskeyViewModel(FakeSession(signedIn = true).apply { serverErrors += PasskeyError.Rejected("limit", 409) })
        vm.add(FakeAuthenticator())
        assertEquals(emptySet<String>(), vm.addHidden.value)
    }

    @Test fun `add problems map to dialogs`() {
        val cases = listOf(
            PasskeyError.AlreadyRegistered() to PasskeyProblem.ALREADY_ADDED,
            PasskeyError.Rejected("exists", 409) to PasskeyProblem.ALREADY_ADDED,
            PasskeyError.Rejected("limit", 409) to PasskeyProblem.LIMIT,
            PasskeyError.Unsupported() to PasskeyProblem.ADD_UNSUPPORTED,
            PasskeyError.RateLimited(null) to PasskeyProblem.ADD_RATE_LIMITED,
            PasskeyError.Rejected("invalid_registration", 400) to PasskeyProblem.ADD_FAILED,
            CoreError.Network(java.io.IOException()) to PasskeyProblem.ADD_OFFLINE,
            CoreError.NotSignedIn() to PasskeyProblem.ADD_FAILED,
            PasskeyError.StepUpRequired() to null,
            PasskeyError.Rejected("stale_sign_in", 401) to null
        )
        cases.forEach { (error, expected) ->
            val vm = PasskeyViewModel(FakeSession(signedIn = true).apply { serverErrors += error })
            vm.add(FakeAuthenticator())
            val state = vm.state.value
            if (expected == null) {
                assertEquals(PasskeyUiState.StartStepUp, state)
            } else {
                assertEquals(PasskeyUiState.Problem(expected, PasskeyDiagnostic.from(error)), state)
            }
        }
    }

    @Test fun `step-up required, sign in again as the same person, then the add is retried`() {
        val session = FakeSession(signedIn = true).apply { serverErrors += PasskeyError.StepUpRequired() }
        val telemetry = RecordingTelemetry().apply { setConsent(TelemetryConsent.FULL) }
        val vm = PasskeyViewModel(session, telemetry)
        val auth = FakeAuthenticator()
        vm.add(auth)
        assertEquals(PasskeyUiState.StartStepUp, vm.state.value)
        assertEquals(emptyList<String>(), telemetry.codes)
        assertEquals(0, auth.creates)
        vm.signInAgainStarted()
        assertEquals(PasskeyUiState.AwaitingSignIn("u1"), vm.state.value)
        vm.signedIn(account("u1"))
        assertEquals(PasskeyUiState.RetryAdd, vm.state.value)
        vm.add(auth)
        assertEquals(PasskeyUiState.Added, vm.state.value)
        assertEquals(1, auth.creates)
    }

    @Test fun `a second stale response does not reopen the browser or report an error`() {
        val session = FakeSession(signedIn = true).apply { repeat(2) { serverErrors += PasskeyError.StepUpRequired() } }
        val telemetry = RecordingTelemetry().apply { setConsent(TelemetryConsent.FULL) }
        val vm = PasskeyViewModel(session, telemetry)
        vm.add(FakeAuthenticator())
        vm.signInAgainStarted()
        vm.signedIn(account("u1"))
        vm.add(FakeAuthenticator())
        assertEquals(PasskeyUiState.NeedsSignInAgain(PasskeyDiagnostic("StepUpRequired")), vm.state.value)
        assertEquals(emptyList<String>(), telemetry.codes)
    }

    @Test fun `signing in again as someone else does not add the passkey there`() {
        val vm = PasskeyViewModel(FakeSession(signedIn = true).apply { serverErrors += PasskeyError.StepUpRequired() })
        vm.add(FakeAuthenticator())
        vm.signInAgainStarted()
        vm.signedIn(account("u2"))
        assertEquals(problem(PasskeyProblem.OTHER_ACCOUNT), vm.state.value)
    }

    @Test fun `server failure shows the same safe details as the opt-in report`() {
        val error = PasskeyApi.failure(503, """{"error":"server_error","error_description":"private@example.test"}""", null, "finish")
        val session = FakeSession(signedIn = true).apply { serverErrors += error }
        val telemetry = RecordingTelemetry()
        val vm = PasskeyViewModel(session, telemetry)
        vm.add(FakeAuthenticator())
        val state = vm.state.value as PasskeyUiState.Problem
        assertEquals("Http / server finish 503 server_error", state.diagnostic.text())
        assertEquals(emptyList<String>(), telemetry.reports)

        telemetry.setConsent(TelemetryConsent.FULL)
        session.serverErrors += error
        vm.add(FakeAuthenticator())
        assertEquals(listOf("Http / server finish 503 server_error"), telemetry.reports)
        assertEquals(listOf("passkey.add.Http"), telemetry.codes)
    }

    @Test fun `a cancel stays silent on screen and in telemetry`() {
        val telemetry = RecordingTelemetry().apply { setConsent(TelemetryConsent.FULL) }
        val vm = PasskeyViewModel(FakeSession(signedIn = true), telemetry)
        val cancel = PasskeyError.Cancelled(
            androidx.credentials.exceptions.CreateCredentialCancellationException("closed")
        ).apply { platform = PasskeyPlatformDetails("example.com", "63:C1:67:17…BA:60", "closed") }
        vm.add(FakeAuthenticator().apply { onCreate = { throw cancel } })
        assertEquals(PasskeyUiState.Idle, vm.state.value)
        vm.signIn(FakeAuthenticator().apply { onSignIn = { throw PasskeyError.Cancelled() } })
        assertEquals(PasskeyUiState.Idle, vm.state.value)
        assertEquals(emptyList<String>(), telemetry.codes)
    }

    @Test fun `an unknown server error string does not enter the diagnostic`() {
        val error = PasskeyApi.failure(400, """{"error":"account_12345"}""", null, "options")
        assertEquals("Rejected / server options 400", PasskeyDiagnostic.from(error).text())
    }

    private class RecordingTelemetry : TelemetryService {
        override var consent = TelemetryConsent.OFF
            private set
        val reports = mutableListOf<String>()
        val codes = mutableListOf<String>()

        override fun setConsent(consent: TelemetryConsent): Boolean {
            this.consent = consent
            return true
        }

        override fun reportError(code: String, detail: String) {
            codes += code
            reports += detail
        }

        override fun reportCrash(kind: String, message: String, stack: String?) = error("Expected a handled error")

        override fun persist() = Unit
        override suspend fun flush() = Unit
        override fun close() = Unit
    }

    @Test fun `an ordinary sign-in does not trigger a retry`() {
        val vm = PasskeyViewModel(FakeSession(signedIn = true))
        vm.signedIn(account("u1"))
        assertEquals(PasskeyUiState.Idle, vm.state.value)
        assertNull((vm.state.value as? PasskeyUiState.AwaitingSignIn)?.userId)
    }
}

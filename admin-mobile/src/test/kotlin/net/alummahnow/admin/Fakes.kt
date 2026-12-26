package net.alummahnow.admin

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.push.PushDevice
import net.alummahnow.admin.review.AnswerActions
import net.alummahnow.admin.security.AppLock
import net.alummahnow.admin.security.StepUp
import net.alummahnow.core.bridge.admin.FixtureReviewService
import net.alummahnow.core.bridge.admin.FlagVerdict
import net.alummahnow.core.bridge.admin.MissedDraft
import net.alummahnow.core.bridge.admin.ReviewService
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.core.bridge.auth.passkey.PasskeyAuthenticator
import net.alummahnow.core.bridge.auth.passkey.RegisteredPasskey
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount

/** A signed-in (or signed-out) session with no browser and no Rust core. */
class FakeSession(signedIn: Boolean = true, private val userId: String = "fx-reviewer") : AccountSession {
    private val account = StudioAccount(userId, "Yusuf Haddad", "reviewer@example.test", null, null, needsReauth = false)
    override val accounts = MutableStateFlow(if (signedIn) listOf(account) else emptyList())
    override val active = MutableStateFlow(if (signedIn) account else null)
    val stepUps = mutableListOf<Int>()
    var signedOut = false

    override fun beginSignIn(mode: SignInMode) = "https://auth.example.test/authorize?client_id=admin"

    override fun beginStepUp(maxAgeSeconds: Int): String {
        stepUps += maxAgeSeconds
        return "https://auth.example.test/authorize?prompt=login&max_age=$maxAgeSeconds"
    }

    override suspend fun completeSignIn(redirectUrl: String): StudioAccount = account.also { active.value = it }

    override fun switchTo(userId: String) = Unit

    override fun setActiveChannel(channelId: String?) = Unit

    override suspend fun signOut(userId: String): String {
        signedOut = true
        active.value = null
        return "https://auth.example.test/logout"
    }

    override suspend fun accessToken(): String? = active.value?.let { "token" }

    /** Errors the "auth server" raises on the next add, in order. */
    val addErrors = ArrayDeque<Exception>()
    var passkeysAdded = 0

    override suspend fun signInWithPasskey(authenticator: PasskeyAuthenticator): StudioAccount {
        authenticator.signIn("""{"challenge":"x"}""")
        return account.also { active.value = it }
    }

    override suspend fun addPasskey(authenticator: PasskeyAuthenticator, name: String?): RegisteredPasskey {
        addErrors.removeFirstOrNull()?.let { throw it }
        authenticator.create("""{"challenge":"x"}""")
        passkeysAdded++
        return RegisteredPasskey("pk$passkeysAdded", name, null)
    }
}

/** The Credential Manager seam for tests. */
class FakePasskeys(override val isSupported: Boolean = true) : PasskeyAuthenticator {
    var signIns = 0
    var creates = 0
    var onSignIn: () -> String = { """{"id":"cred"}""" }

    override suspend fun signIn(requestJson: String): String {
        signIns++
        return onSignIn()
    }

    override suspend fun create(requestJson: String): String {
        creates++
        return """{"id":"new"}"""
    }
}

/** A phone without Firebase, as every build without the owner's config is, until a test changes it. */
class FakePushDevice : PushDevice {
    override var isConfigured = false
    override var isAllowed = true
    var token: String? = "token-1"

    override suspend fun token(): String? = token

    override suspend fun dropToken() {
        token = null
    }
}

class FakeServices(
    context: Context,
    val fixture: FixtureReviewService = FixtureReviewService(),
    override val session: FakeSession = FakeSession(),
    unlocked: Boolean = true,
    override val board: BoardServices? = null,
    override val review: ReviewService = fixture
) : AdminServices {
    override val push = fixture
    override val pushDevice = FakePushDevice()
    override val prefs = AdminPrefs(context)
    override val lock = AppLock().also { if (unlocked) it.unlocked() }
    override val stepUp = StepUp()
}

/** The review queue of someone whose place on the staff the test sets. */
class StaffReview(fixture: FixtureReviewService, var me: () -> StaffProfile) : ReviewService by fixture {
    override suspend fun profile(): StaffProfile = me()
}

/** Keeps what was said of the check, and has it all saved at once. */
class FakeAnswers : AnswerActions {
    val asked = mutableListOf<String>()

    override fun answer(flag: String, verdict: FlagVerdict?, reason: String) {
        asked += "$flag $verdict $reason"
    }

    override fun answerRestWrong() {
        asked += "rest"
    }

    override fun saveMissed(draft: MissedDraft, replacing: String?, onSaved: () -> Unit) {
        asked += "missed ${draft.category} ${draft.atMs} ${draft.note} $replacing"
        onSaved()
    }

    override fun removeMissed(missed: String) {
        asked += "remove $missed"
    }

    override fun setClean(clean: Boolean) {
        asked += "clean $clean"
    }

    override fun dismissFailure() = Unit
}

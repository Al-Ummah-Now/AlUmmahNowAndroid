"""Which calls the app's repositories make, and which of them the QA read check asks (QaReadCheckTest.kt).

`python3 scripts/qa_reads.py` fails on a pull request when a repository gets a new call that is neither in the check nor
listed below with the reason it is not. `--self-test` checks the script itself.
"""
import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = ROOT / "core-bridge/src/main/kotlin/net/alummahnow/core/bridge"
CHECK = ROOT / "core-bridge/src/test/kotlin/net/alummahnow/core/bridge/QaReadCheckTest.kt"
# Samples and stand-ins that ask no server.
STAND_IN = re.compile(r"^(Demo|Fixture|Sample|Null|No[A-Z]|Fake|Unavailable|Guest)")

# Reason: {type: calls}. "*" is every call of the type; "top" is a function outside any type.
NOT_CHECKED = {
    "carries other calls and reads no answer of its own": {
        "AdminHttp": "*", "top": "withNativeProof", "SessionAuthBridge": "*", "CoreAccountSession": "*",
        "WidgetReader": "read", "AdminWidgetReader": "read", "DuplicateJobPoller": "*", "PushRegistration": "*",
        "CoreStudioRepository": "call", "DefaultNetworkWatch": "*", "PickedFileCopy": "*",
    },
    "changes something, and the check leaves nothing behind": {
        "HttpAdminAlerts": "set", "HttpAdminChecks": "set", "HttpAdminDecisions": "decide", "HttpAdminPeople": "change",
        "HttpAdminWork": "ask close retry",
        "HttpAppPushRegistrar": "*", "HttpAvatarUploader": "*", "HttpAttestationApi": "*", "PlayIntegrityProofProvider": "*",
        "HttpLiveRepository": "beat",
        "NotificationsApi": "markAllRead markSeen setCategory updateQuietHours",
        "HttpReviewService":
            "answer claim decide recordCapture register removeMissed reveal saveMissed setClean unregister",
        "CoreCollaborationsRepository": "accept decline leave save saveSettings", "top": "applyAfterUpload inviteAfterUpload",
        "CoreChannelTeamRepository": "accept cancelInvite changeRole decline invite removeMember",
        "CoreStudioRepository":
            "acceptCreatorTerms addToPlaylist addToPlaylists appealReview bulkUpdate cancelSchedule createChannel "
            "createLiveStream createPlaylist delete deleteLiveStream "
            "deletePermanently endLiveStream hideCommentAuthor moderateComment publishNow removeFromPlaylist reportComment "
            "reprocess restore resubmitReview schedule sendLiveChat startLiveStream update updateLiveStream",
        "CoreUploadQueue": "*", "UploadFollowUp": "step",
        "CoreTelemetryService": "*",
        "CoreViewerRepository":
            "approveComment clearHistory createPlaylist createProfile createTextPost deleteComment deletePost "
            "deletePostComment editComment editPostComment eraseData moderateChat postComment postPostComment recordProgress "
            "removeFromHistory removeImage report resubscribe sendChat setAutoplayNext setBell setCommentLiked setHistoryPaused "
            "setInPlaylist setLiked setPostCommentLiked setPostLiked setSubscribed setWatchLater unsubscribeEverywhere "
            "updatePostContent updateProfile uploadImage videoDownload visitChannel vote",
    },
    "asks the website, not an API, and an answer that cannot be read only opens Studio's website; AppCertificatesTest": {
        "SiteAppCertificates": "of",
    },
    "help for the tag box, which works the same without an answer or on a server without the route": {
        "CoreStudioRepository": "itemTagSuggestions tagCounterparts tagSuggestions",
    },
    "part of deleting the account": {"AccountDeletion": "*", "HttpDeletionApi": "*"},
    "part of a passkey sign-in, which needs a device": {"PasskeyApi": "*", "PasskeyFlow": "*"},
    "answers with a stream key, which stays out of CI": {"CoreStudioRepository": "encoderIngest liveIngest"},
    "none is a good answer, and so is one it cannot read: no ad. OwnAdsTest and HttpAdsApiTest": {
        "HttpAdsApi": "*", "OwnAds": "*",
    },
    "a file as it is, with no fields to read": {
        "HttpReviewService": "media picture", "CoreViewerRepository": "exportData",
    },
    "asked by HttpAdminDecisions.list and .detail": {
        name: "*" for name in ("VideoQueue ReportQueue TextQueue AppealQueue KidsQueue AccessQueue ApprovalQueue MessageQueue "
                               "CategoryQueue").split()
    },
    "Core reads the answer, and its library does not run on the JVM: the desktop apps' check asks it": {
        "CoreDuplicatesRepository": "*", "CorePlaylistSuggestRepository": "*", "CoreStudioRepository": "suggestions",
    },
}


def calls(sources=None):
    """{type: {its calls}} of every suspend function that is not private."""
    texts = sources if sources is not None else [
        path.read_text(encoding="utf-8") for path in sorted(SOURCES.rglob("*.kt"))]
    found = {}
    for text in texts:
        owner = None
        for line in text.split("\n"):
            if start := re.match(r"(?:@\w+(?:\([^)]*\))? )*(?:\w+ )*?(class|object|interface) (\w+)", line):
                owner = None if start[1] == "interface" else start[2]
                continue
            call = re.match(r"(    )?((?:\w+ )*)fun (?:<[^>]+> )?(?:\w+\.)?(\w+)", line)
            if not call or "suspend" not in call[2] or "private" in call[2]:
                continue
            name = owner if call[1] else "top"
            if name and not STAND_IN.match(name):
                found.setdefault(name, set()).add(call[3])
    return found


def checked(text=None):
    """{type: {calls}} the check asks. A name counts only when the code that follows it makes that call."""
    text = text if text is not None else CHECK.read_text(encoding="utf-8")
    text = re.sub(r'val name = "([\w.]+)"\n\s*list\(name', r'list("\1"', text)
    found = {}
    for name in re.finditer(r'(?:read|list)\("(\w+)\.(\w+)"', text):
        following = re.split(r'(?:read|list|leaveOut)\("', text[name.end():], maxsplit=1)[0]
        if re.search(rf"\.{name[2]}\(", following):
            found.setdefault(name[1], set()).add(name[2])
    return found


def problems(offered, asked, not_checked):
    """What is wrong, in words: calls nobody accounts for, and names that no longer exist."""
    excused, wrong = {}, []
    for types in not_checked.values():
        for owner, names in types.items():
            excused.setdefault(owner, set()).update(offered.get(owner, set()) if names == "*" else names.split())
            if owner not in offered:
                wrong.append(f"{owner} is listed in NOT_CHECKED, but there is no such type")
    for owner, names in sorted(offered.items()):
        for name in sorted(names - asked.get(owner, set()) - excused.get(owner, set())):
            wrong.append(f"{owner}.{name} is not in QaReadCheckTest.kt. Add it there if it reads, or to NOT_CHECKED in "
                         "scripts/qa_reads.py with the reason if it does not")
    for owner in sorted(asked.keys() | excused.keys()):
        for name in sorted((asked.get(owner, set()) | excused.get(owner, set())) - offered.get(owner, set())):
            wrong.append(f"{owner}.{name} is named, but there is no such call")
        for name in sorted(asked.get(owner, set()) & excused.get(owner, set())):
            wrong.append(f"{owner}.{name} is in the check and in NOT_CHECKED")
    return wrong


class SelfTest(unittest.TestCase):
    SOURCE = ("class HttpThings(\n    private val a: Int\n) {\n    override suspend fun list(): Int = 1\n"
              "    private suspend fun call() {}\n    fun plain() {}\n    suspend fun set() {}\n}\n"
              "class DemoThings {\n    suspend fun list() {}\n}\ninterface Things {\n    suspend fun list()\n}\n")

    def test_finds_the_calls_a_type_offers(self):
        self.assertEqual({"HttpThings": {"list", "set"}}, calls([self.SOURCE]))

    def test_a_new_read_must_be_in_the_check_or_excused(self):
        offered = calls([self.SOURCE])
        self.assertEqual(2, len(problems(offered, {}, {})))
        asked = checked('list("HttpThings.list") { things.list() }')
        self.assertEqual([], problems(offered, asked, {"writes": {"HttpThings": "set"}}))

    def test_a_name_without_its_call_does_not_count(self):
        self.assertEqual({}, checked('read("HttpThings.list") { things.other() }\nread("A.b") { a.list() }'))

    def test_names_that_are_gone_are_told(self):
        self.assertEqual(1, len(problems({"A": {"b"}}, {"A": {"b", "c"}}, {})))


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        unittest.main(argv=sys.argv[:1])
    found = problems(calls(), checked(), NOT_CHECKED)
    for problem in found:
        print(f"::error::{problem}")
    asked = sum(len(names) for names in checked().values())
    print(f"The QA read check asks {asked} reads")
    sys.exit(1 if found else 0)

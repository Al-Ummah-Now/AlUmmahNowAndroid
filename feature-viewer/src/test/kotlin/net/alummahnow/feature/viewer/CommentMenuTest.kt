package net.alummahnow.feature.viewer

import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.core.bridge.viewer.ViewerComment
import net.alummahnow.core.bridge.viewer.ViewerOwnership
import net.alummahnow.feature.viewer.comments.CommentMenuItem.BLOCK
import net.alummahnow.feature.viewer.comments.CommentMenuItem.DELETE
import net.alummahnow.feature.viewer.comments.CommentMenuItem.EDIT
import net.alummahnow.feature.viewer.comments.CommentMenuItem.REPORT
import net.alummahnow.feature.viewer.comments.commentMenu
import org.junit.Assert.assertEquals
import org.junit.Test

/** The website's rule: the viewer's own comment never offers Report or Block. */
class CommentMenuTest {
    private val salma = ViewerOwnership("u-salma", setOf("ch-noor"))

    private fun comment(userId: String?, channelId: String? = null) =
        ViewerComment("c1", "Salam", CommentAuthor(userId, channelId, "Someone", null, null), 0, 0, 0, false, false, false, false)

    @Test
    fun ownCommentOffersEditAndDeleteOnly() {
        assertEquals(listOf(EDIT, DELETE), commentMenu(comment("u-salma"), salma))
    }

    @Test
    fun ownCommentWrittenAsAnyChannelIsStillOwn() {
        // Written by Salma while acting as a channel, whichever identity she acts as now
        assertEquals(listOf(EDIT, DELETE), commentMenu(comment("u-salma", "ch-other"), salma))
    }

    @Test
    fun ownCommentAsTheActingChannelOffersEditAndDelete() {
        // Acting as Noor (the "Acting as" rule): what Salma wrote as Noor is editable
        assertEquals(listOf(EDIT, DELETE), commentMenu(comment("u-salma", "ch-noor"), salma, actingChannelId = "ch-noor"))
    }

    @Test
    fun ownCommentAsAnotherIdentityIsOwnButNotEditableHere() {
        // Acting as Noor, a comment Salma wrote as another channel: still hers, so no Report or Block; edit it as that identity
        assertEquals(emptyList<Any>(), commentMenu(comment("u-salma", "ch-other"), salma, actingChannelId = "ch-noor"))
    }

    @Test
    fun someoneElsesCommentOffersReportAndBlock() {
        assertEquals(listOf(REPORT, BLOCK), commentMenu(comment("u-yusuf"), salma))
    }

    @Test
    fun commentByAChannelTheViewerManagesIsOwn() {
        // Another manager of Noor wrote it as Noor: no Report or Block; the server lets only the writer edit
        val menu = commentMenu(comment("u-yusuf", "ch-noor"), salma)
        assertEquals(emptyList<Any>(), menu)
    }

    @Test
    fun videoOwnerAlsoDeletesSomeoneElsesComment() {
        assertEquals(listOf(DELETE, REPORT, BLOCK), commentMenu(comment("u-yusuf"), salma, videoOwner = true))
    }

    @Test
    fun videoOwnerDeletesAManagedChannelsCommentWithoutReportOrBlock() {
        assertEquals(listOf(DELETE), commentMenu(comment("u-yusuf", "ch-noor"), salma, videoOwner = true))
    }

    @Test
    fun guestSeesReportAndBlock() {
        assertEquals(listOf(REPORT, BLOCK), commentMenu(comment("u-salma", "ch-noor"), ViewerOwnership.NONE))
    }

    @Test
    fun authorWithoutAnIdCannotBeBlocked() {
        assertEquals(listOf(REPORT), commentMenu(comment(null), salma))
    }
}

/*
 * Briar Desktop
 * Copyright (C) 2021-2023 The Briar Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package app.tryphonius.desktop.forum

import androidx.compose.runtime.mutableStateListOf
import app.tryphonius.desktop.forum.conversation.ForumConversationViewModel
import app.tryphonius.desktop.threadedgroup.ThreadedGroupListViewModel
import app.tryphonius.desktop.threadedgroup.ThreadedGroupMessageReadEvent
import app.tryphonius.desktop.threading.BriarExecutors
import app.tryphonius.desktop.utils.removeFirst
import app.tryphonius.desktop.utils.replaceFirst
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.bramble.api.db.Transaction
import org.briarproject.bramble.api.db.TransactionManager
import org.briarproject.bramble.api.event.Event
import org.briarproject.bramble.api.event.EventBus
import org.briarproject.bramble.api.lifecycle.LifecycleManager
import org.briarproject.bramble.api.sync.ClientId
import org.briarproject.bramble.api.sync.GroupId
import org.briarproject.briar.api.client.PostHeader
import org.briarproject.briar.api.forum.ForumManager
import org.briarproject.briar.api.forum.event.ForumPostReceivedEvent
import javax.inject.Inject

class ForumListViewModel
@Inject constructor(
    private val forumManager: ForumManager,
    threadViewModel: ForumConversationViewModel,
    briarExecutors: BriarExecutors,
    lifecycleManager: LifecycleManager,
    db: TransactionManager,
    eventBus: EventBus,
) : ThreadedGroupListViewModel<ForumConversationViewModel, ForumItem>(
    threadViewModel, briarExecutors, lifecycleManager, db, eventBus
) {

    companion object {
        private val LOG = KotlinLogging.logger {}
    }

    override val clientId: ClientId = ForumManager.CLIENT_ID

    override val _groupList = mutableStateListOf<ForumItem>()

    override fun eventOccurred(e: Event) {
        super.eventOccurred(e)
        when (e) {
            is ForumPostReceivedEvent -> {
                updateItem(e.groupId) { it.updateOnPostReceived(e.header) }
            }

            is ThreadedGroupMessageReadEvent -> {
                if (e.clientId != clientId) return
                updateItem(e.groupId) { it.updateOnPostsRead(e.numMarkedRead) }
            }
        }
    }

    override fun createGroupItem(txn: Transaction, id: GroupId) = ForumItem(
        forum = forumManager.getForum(txn, id),
        groupCount = forumManager.getGroupCount(txn, id),
    )

    override fun createGroup(name: String) = runOnDbThread {
        forumManager.addForum(name)
    }

    override fun loadGroups(txn: Transaction) =
        forumManager.getForums(txn).map { forums ->
            ForumItem(
                forum = forums,
                groupCount = forumManager.getGroupCount(txn, forums.id),
            )
        }

    override fun addOwnMessage(header: PostHeader) {
        selectedGroupId.value?.let { id -> updateItem(id) { it.updateOnPostReceived(header) } }
    }

    private fun updateItem(groupId: GroupId, update: (ForumItem) -> ForumItem) =
        _groupList.replaceFirst({ it.id == groupId }, update)

    override fun removeItem(groupId: GroupId) =
        _groupList.removeFirst { it.id == groupId }
}

package com.cellclaw.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cellclaw.agent.AgentLoop
import com.cellclaw.memory.ConversationStore
import com.cellclaw.memory.ConversationSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val conversationStore: ConversationStore,
    private val agentLoop: AgentLoop
) : ViewModel() {

    private val _conversations = MutableStateFlow<List<ConversationSummary>>(emptyList())
    val conversations: StateFlow<List<ConversationSummary>> = _conversations.asStateFlow()

    private val _currentId = MutableStateFlow(conversationStore.currentId())
    val currentId: StateFlow<String> = _currentId.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _conversations.value = conversationStore.listConversations()
            _currentId.value = conversationStore.currentId()
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            val wasCurrent = conversationStore.currentId() == id
            conversationStore.deleteConversation(id)
            if (wasCurrent) {
                val newId = conversationStore.createConversation()
                agentLoop.switchConversation(newId)
            }
            refresh()
        }
    }
}

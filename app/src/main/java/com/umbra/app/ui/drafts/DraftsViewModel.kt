package com.umbra.app.ui.drafts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.nip37.Draft
import com.umbra.app.domain.nip37.DraftSync
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.DraftRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class DraftsState(
    val drafts: List<Draft> = emptyList(),
    val isLoading: Boolean = true,
    val privateRelaysConfigured: Boolean = false,
    /** Drafts edited here not yet on the relays, plus wraps from other devices still locked. */
    val waitingCount: Int = 0,
    val isSyncing: Boolean = false,
    val syncFailed: Boolean = false
)

private data class SyncRun(val isSyncing: Boolean = false, val failed: Boolean = false)

/** The account's drafts and their sync with the private relays (see DraftSync). */
@HiltViewModel
class DraftsViewModel @Inject constructor(
    userPreferences: UserPreferences,
    private val draftRepository: DraftRepository,
    private val draftSync: DraftSync
) : ViewModel() {

    private val owner: String? = userPreferences.getPublicKey()?.lowercase()?.takeIf { userPreferences.canSignWithAmber() }
    private val syncRun = MutableStateFlow(SyncRun())

    val state: StateFlow<DraftsState> = combine(
        owner?.let(draftRepository::observeDrafts) ?: flowOf(emptyList()),
        draftSync.privateRelays,
        draftSync.lockedCount,
        syncRun
    ) { drafts, privateRelays, locked, run ->
        DraftsState(
            drafts = drafts,
            isLoading = false,
            privateRelaysConfigured = privateRelays.isNotEmpty(),
            waitingCount = drafts.count { it.dirty } + locked,
            isSyncing = run.isSyncing,
            syncFailed = run.failed
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DraftsState())

    fun delete(id: String) {
        val owner = owner ?: return
        viewModelScope.launch {
            draftRepository.deleteDraft(owner, id)
            draftSync.requestSync()
        }
    }

    /** Syncs now, asking the signer when it won't decrypt or sign silently. */
    fun syncNow() {
        if (syncRun.value.isSyncing) return
        syncRun.value = SyncRun(isSyncing = true)
        viewModelScope.launch {
            val done = runCatching { draftSync.syncNow() }.getOrDefault(false)
            syncRun.update { SyncRun(isSyncing = false, failed = !done) }
        }
    }
}

package com.github.aashishvibhu.credentialmanagement.ui.credentiallist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.aashishvibhu.credentialmanagement.data.local.LocalCredentialRepository
import com.github.aashishvibhu.credentialmanagement.domain.model.Credential
import com.github.aashishvibhu.credentialmanagement.sync.SyncState
import com.github.aashishvibhu.credentialmanagement.sync.VaultSyncManager
import com.github.aashishvibhu.credentialmanagement.ui.biometric.LockStateManager
import com.github.aashishvibhu.credentialmanagement.util.ConnectivityChecker
import com.github.aashishvibhu.credentialmanagement.util.SecureClipboard
import com.github.aashishvibhu.credentialmanagement.util.userMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CredentialListViewModel @Inject constructor(
    private val localRepo: LocalCredentialRepository,
    private val vaultSyncManager: VaultSyncManager,
    private val lockStateManager: LockStateManager,
    private val connectivityChecker: ConnectivityChecker,
    private val clipboard: SecureClipboard
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    val syncState: StateFlow<SyncState> = vaultSyncManager.syncState

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // Gated on the lock state: while locked, the decrypted list is wiped from memory
    val credentials: StateFlow<List<Credential>> = combine(
        localRepo.getAll(),
        _searchQuery,
        lockStateManager.isLocked
    ) { list, query, locked ->
        when {
            locked -> emptyList()
            query.isBlank() -> list
            else -> list.filter { c ->
                c.title.contains(query, ignoreCase = true) ||
                c.username.contains(query, ignoreCase = true) ||
                c.url.contains(query, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The list as shown: logins sharing a service name are collapsed into one group row. */
    val entries: StateFlow<List<VaultEntry>> = credentials
        .map { groupCredentials(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var recentlyDeleted: Credential? = null

    fun clearError() { _errorMessage.value = null }

    fun onSearchQueryChange(query: String) { _searchQuery.value = query }

    fun deleteCredential(credential: Credential) {
        recentlyDeleted = credential
        viewModelScope.launch {
            if (!connectivityChecker.isOnline()) {
                _errorMessage.value = "No internet connection."
                recentlyDeleted = null
                return@launch
            }
            try {
                vaultSyncManager.withVaultWrite {
                    val remote = vaultSyncManager.pullLatestCredentials()
                    val reduced = remote.filter { it.id != credential.id }
                    vaultSyncManager.pushFullVault(reduced)
                    localRepo.delete(credential.id)
                }
            } catch (e: Exception) {
                _errorMessage.value = e.userMessage("Couldn't delete")
                recentlyDeleted = null
            }
        }
    }

    fun undoDelete() {
        recentlyDeleted?.let { cred ->
            viewModelScope.launch {
                if (!connectivityChecker.isOnline()) {
                    _errorMessage.value = "No internet connection."
                    return@launch
                }
                try {
                    vaultSyncManager.withVaultWrite {
                        val remote = vaultSyncManager.pullLatestCredentials()
                        // Skip if the delete never reached Drive, so the login isn't listed twice
                        val restored = if (remote.any { it.id == cred.id }) remote else remote + cred
                        vaultSyncManager.pushFullVault(restored)
                        localRepo.save(cred)
                    }
                } catch (e: Exception) {
                    _errorMessage.value = e.userMessage("Couldn't restore")
                }
            }
        }
        recentlyDeleted = null
    }

    /** Copies to the clipboard; cleared after 30 s unless something else was copied since. */
    fun copyToClipboard(text: String, label: String) = clipboard.copy(text, label)

    /** Marks one backup code as used on every device. */
    fun markCodeUsed(credential: Credential, code: String) {
        viewModelScope.launch {
            if (!connectivityChecker.isOnline()) {
                _errorMessage.value = "No internet connection. The code wasn't marked as used."
                return@launch
            }
            try {
                val now = System.currentTimeMillis()
                vaultSyncManager.updateCredential(credential.id) { c ->
                    c.copy(backupCodes = c.backupCodes.map { if (it.code == code && !it.isUsed) it.copy(usedAt = now) else it })
                }
            } catch (e: Exception) {
                _errorMessage.value = e.userMessage("Couldn't mark the code as used")
            }
        }
    }
}

package com.github.aashishvibhu.credentialmanagement.ui.credentialdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.aashishvibhu.credentialmanagement.data.local.LocalCredentialRepository
import com.github.aashishvibhu.credentialmanagement.domain.BackupCodeParser
import com.github.aashishvibhu.credentialmanagement.domain.model.BackupCode
import com.github.aashishvibhu.credentialmanagement.domain.model.Credential
import com.github.aashishvibhu.credentialmanagement.util.SecureClipboard
import com.github.aashishvibhu.credentialmanagement.sync.VaultSyncManager
import com.github.aashishvibhu.credentialmanagement.ui.credentiallist.serviceKey
import com.github.aashishvibhu.credentialmanagement.util.ConnectivityChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.github.aashishvibhu.credentialmanagement.util.passwordStrength as strengthOf
import com.github.aashishvibhu.credentialmanagement.util.userMessage
import javax.inject.Inject

@HiltViewModel
class CredentialDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val localRepo: LocalCredentialRepository,
    private val vaultSyncManager: VaultSyncManager,
    private val connectivityChecker: ConnectivityChecker,
    private val clipboard: SecureClipboard
) : ViewModel() {

    /** Codes pulled from pasted text, waiting for the user to check them. */
    data class CodeReview(val codes: List<String>, val hasExisting: Boolean)

    val credentialId: String = checkNotNull(savedStateHandle["credentialId"])
    val isNew: Boolean = credentialId == "new"

    // "Add another account" from a group row pre-fills the service name
    private val _title    = MutableStateFlow(if (isNew) savedStateHandle.get<String>("service").orEmpty() else "")
    private val _username = MutableStateFlow("")
    private val _password = MutableStateFlow("")
    private val _url      = MutableStateFlow("")
    private val _notes    = MutableStateFlow("")

    private val _passwordVisible = MutableStateFlow(false)
    private val _isLoading       = MutableStateFlow(!isNew)
    private val _isSaving        = MutableStateFlow(false)
    private val _errorMessage    = MutableStateFlow<String?>(null)
    private val _navEvent        = MutableSharedFlow<Unit>()

    val title:           StateFlow<String>  = _title.asStateFlow()
    val username:        StateFlow<String>  = _username.asStateFlow()
    val password:        StateFlow<String>  = _password.asStateFlow()
    val url:             StateFlow<String>  = _url.asStateFlow()
    val notes:           StateFlow<String>  = _notes.asStateFlow()
    val passwordVisible: StateFlow<Boolean> = _passwordVisible.asStateFlow()
    val isLoading:       StateFlow<Boolean> = _isLoading.asStateFlow()
    val isSaving:        StateFlow<Boolean> = _isSaving.asStateFlow()
    val errorMessage:    StateFlow<String?> = _errorMessage.asStateFlow()
    val navEvent:        SharedFlow<Unit>   = _navEvent

    // ── Backup codes ──────────────────────────────────────────────────────────
    private val _backupCodes  = MutableStateFlow<List<BackupCode>>(emptyList())
    private val _codeReview   = MutableStateFlow<CodeReview?>(null)
    private val _codesUnsaved = MutableStateFlow(false)
    private val _codeCopied   = MutableSharedFlow<String>()

    val backupCodes:  StateFlow<List<BackupCode>> = _backupCodes.asStateFlow()
    val codeReview:   StateFlow<CodeReview?>      = _codeReview.asStateFlow()
    /** Codes were added or replaced and only reach Drive on Save. */
    val codesUnsaved: StateFlow<Boolean>          = _codesUnsaved.asStateFlow()
    /** Emits a code after it was copied, so the screen can offer "Mark as used?". */
    val codeCopied:   SharedFlow<String>          = _codeCopied

    /** Codes as last saved; marking one of these used is saved to Drive straight away. */
    private var savedCodes: Set<String> = emptySet()

    val canSave: StateFlow<Boolean> = combine(_title, _username) { t, u ->
        t.isNotBlank() && u.isNotBlank()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val passwordStrength: StateFlow<Float> = _password.map { strengthOf(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0f)

    private val otherCredentials = localRepo.getAll().map { list -> list.filter { it.id != credentialId } }

    /** Existing service names matching what's typed, so a new login can join an existing group. */
    val serviceSuggestions: StateFlow<List<String>> = combine(otherCredentials, _title) { list, typed ->
        val typedKey = serviceKey(typed)
        list.map { it.title.trim() }
            .distinctBy { serviceKey(it) }
            .filter { serviceKey(it) != typedKey && serviceKey(it).contains(typedKey) }
            .sortedBy { it.lowercase() }
            .take(6)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many other logins share this service name, i.e. the group this login will sit in. */
    val sameServiceCount: StateFlow<Int> = combine(otherCredentials, _title) { list, typed ->
        val typedKey = serviceKey(typed)
        if (typedKey.isEmpty()) 0 else list.count { serviceKey(it.title) == typedKey }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private var originalCreatedAt: Long = 0L

    init { if (!isNew) load() }

    fun clearError() { _errorMessage.value = null }

    private fun load() = viewModelScope.launch {
        localRepo.getById(credentialId)?.let { c ->
            _title.value    = c.title
            _username.value = c.username
            _password.value = c.password
            _url.value      = c.url
            _notes.value    = c.notes
            _backupCodes.value = c.backupCodes
            savedCodes = c.backupCodes.map { it.code }.toSet()
            originalCreatedAt = c.createdAt
        }
        _isLoading.value = false
    }

    fun onTitleChange(v: String)    { _title.value = v }
    fun onUsernameChange(v: String) { _username.value = v }
    fun onPasswordChange(v: String) { _password.value = v }
    fun onUrlChange(v: String)      { _url.value = v }
    fun onNotesChange(v: String)    { _notes.value = v }
    fun togglePasswordVisibility()  { _passwordVisible.value = !_passwordVisible.value }

    fun generatePassword() {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#\$%^&*"
        _password.value = (1..16).map { chars.random() }.joinToString("")
    }

    // ── Backup codes ──────────────────────────────────────────────────────────

    /** Finds codes in pasted or typed text and opens the review step. */
    fun reviewCodes(text: String) {
        val found = BackupCodeParser.parse(text)
        if (found.isEmpty()) {
            _errorMessage.value = "No backup codes found. Copy the codes from the website and try again."
            return
        }
        _codeReview.value = CodeReview(found, hasExisting = _backupCodes.value.isNotEmpty())
    }

    fun removeFromReview(code: String) {
        val review = _codeReview.value ?: return
        val left = review.codes - code
        _codeReview.value = if (left.isEmpty()) null else review.copy(codes = left)
    }

    fun cancelReview() { _codeReview.value = null }

    /** Adds the reviewed codes, or replaces the existing ones. Saved to Drive with Save. */
    fun confirmReview(replace: Boolean) {
        val review = _codeReview.value ?: return
        val fresh = review.codes.map { BackupCode(it) }
        _backupCodes.value = if (replace) fresh else {
            val known = _backupCodes.value.map { BackupCodeParser.normalized(it.code) }.toSet()
            _backupCodes.value + fresh.filter { BackupCodeParser.normalized(it.code) !in known }
        }
        _codesUnsaved.value = true
        _codeReview.value = null
    }

    fun copyCode(code: String) {
        clipboard.copy(code, "Backup code")
        viewModelScope.launch { _codeCopied.emit(code) }
    }

    /**
     * Marks a code used (or unused again). For a saved login the change goes to Drive right away,
     * so another phone can't offer the same code; it's undone here if that fails.
     */
    fun setCodeUsed(code: String, used: Boolean) {
        val previousUsedAt = _backupCodes.value.firstOrNull { it.code == code }?.usedAt
        val usedAt = if (used) System.currentTimeMillis() else null
        setUsedAt(code, usedAt)
        if (isNew || code !in savedCodes) return

        viewModelScope.launch {
            try {
                if (!connectivityChecker.isOnline()) throw java.net.UnknownHostException()
                vaultSyncManager.updateCredential(credentialId) { c ->
                    c.copy(backupCodes = c.backupCodes.map { if (it.code == code) it.copy(usedAt = usedAt) else it })
                }
            } catch (e: Exception) {
                // Undo only this code, so other codes changed meanwhile keep their state
                setUsedAt(code, previousUsedAt)
                _errorMessage.value = e.userMessage("Couldn't update the code")
            }
        }
    }

    private fun setUsedAt(code: String, usedAt: Long?) {
        _backupCodes.value = _backupCodes.value.map { if (it.code == code) it.copy(usedAt = usedAt) else it }
    }

    fun save() {
        if (!canSave.value || _isSaving.value) return
        viewModelScope.launch {
            if (!connectivityChecker.isOnline()) {
                _errorMessage.value = "No internet connection. Please try again."
                return@launch
            }
            _isSaving.value = true
            try {
                // Pull latest vault from Drive, add our credential, upload back, as one locked step
                vaultSyncManager.withVaultWrite {
                    val remote = vaultSyncManager.pullLatestCredentials()
                    val now = System.currentTimeMillis()
                    val credential = if (isNew) {
                        Credential(
                            title    = _title.value.trim(),
                            username = _username.value.trim(),
                            password = _password.value,
                            url      = _url.value.trim(),
                            notes    = _notes.value.trim(),
                            createdAt = now,
                            updatedAt = now,
                            backupCodes = _backupCodes.value
                        )
                    } else {
                        Credential(
                            id       = credentialId,
                            title    = _title.value.trim(),
                            username = _username.value.trim(),
                            password = _password.value,
                            url      = _url.value.trim(),
                            notes    = _notes.value.trim(),
                            createdAt = originalCreatedAt,
                            updatedAt = now,
                            backupCodes = _backupCodes.value
                        )
                    }
                    val merged = (remote.filter { it.id != credentialId } + credential)
                    vaultSyncManager.pushFullVault(merged)
                    localRepo.save(credential)
                }
                _navEvent.emit(Unit)
            } catch (e: Exception) {
                _errorMessage.value = e.userMessage("Couldn't save")
            } finally {
                _isSaving.value = false
            }
        }
    }

    fun delete() {
        if (isNew) return
        viewModelScope.launch {
            if (!connectivityChecker.isOnline()) {
                _errorMessage.value = "No internet connection. Please try again."
                return@launch
            }
            _isSaving.value = true
            try {
                // Pull latest vault, remove credential, upload back, as one locked step
                vaultSyncManager.withVaultWrite {
                    val remote = vaultSyncManager.pullLatestCredentials()
                    val reduced = remote.filter { it.id != credentialId }
                    vaultSyncManager.pushFullVault(reduced)
                    localRepo.delete(credentialId)
                }
                _navEvent.emit(Unit)
            } catch (e: Exception) {
                _errorMessage.value = e.userMessage("Couldn't delete")
            } finally {
                _isSaving.value = false
            }
        }
    }
}

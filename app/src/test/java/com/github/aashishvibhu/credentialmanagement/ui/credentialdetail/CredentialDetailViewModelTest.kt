package com.github.aashishvibhu.credentialmanagement.ui.credentialdetail

import androidx.lifecycle.SavedStateHandle
import com.github.aashishvibhu.credentialmanagement.data.local.LocalCredentialRepository
import com.github.aashishvibhu.credentialmanagement.domain.model.Credential
import com.github.aashishvibhu.credentialmanagement.sync.VaultSyncManager
import com.github.aashishvibhu.credentialmanagement.util.ConnectivityChecker
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import com.github.aashishvibhu.credentialmanagement.domain.model.BackupCode
import com.github.aashishvibhu.credentialmanagement.util.SecureClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CredentialDetailViewModelTest {

    private val localRepo          = mockk<LocalCredentialRepository>()
    private val vaultSyncManager   = mockk<VaultSyncManager>()
    private val connectivityChecker = mockk<ConnectivityChecker>()
    private val clipboard           = mockk<SecureClipboard>(relaxed = true)
    private val testDispatcher     = UnconfinedTestDispatcher()

    // Already in the vault: two Google accounts and one GitHub
    private val existing = listOf(
        Credential(id = "g1", title = "Google", username = "a@gmail.com", password = "p"),
        Credential(id = "g2", title = "google", username = "b@gmail.com", password = "p"),
        Credential(id = "gh", title = "GitHub", username = "dev", password = "p")
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { connectivityChecker.isOnline() } returns true
        every { localRepo.getAll() } returns flowOf(existing)
        coJustRun { localRepo.save(any()) }
        coJustRun { vaultSyncManager.pushFullVault(any()) }
        // Run locked blocks directly; the lock itself is tested in VaultSyncManagerTest
        coEvery { vaultSyncManager.withVaultWrite(any<suspend () -> Any?>()) } coAnswers {
            firstArg<suspend () -> Any?>().invoke()
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newVm(id: String = "new", service: String? = null) = CredentialDetailViewModel(
        SavedStateHandle(mapOf("credentialId" to id, "service" to service)),
        localRepo,
        vaultSyncManager,
        connectivityChecker,
        clipboard
    )

    // ── canSave ───────────────────────────────────────────────────────────────

    @Test
    fun `canSave is false when title and username are blank`() {
        val vm = newVm()
        assertFalse(vm.canSave.value)
    }

    @Test
    fun `canSave is false when only title is set`() {
        val vm = newVm()
        vm.onTitleChange("GitHub")
        assertFalse(vm.canSave.value)
    }

    @Test
    fun `canSave becomes true when both title and username are set`() = runTest {
        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.canSave.collect {} }
        vm.onTitleChange("GitHub")
        vm.onUsernameChange("user@example.com")
        assertTrue(vm.canSave.value)
        job.cancel()
    }

    // ── save ─────────────────────────────────────────────────────────────────

    @Test
    fun `save pulls latest vault and uploads merged result`() = runTest {
        val existingRemote = Credential(
            id = "existing-1", title = "Old", username = "old",
            password = "old", updatedAt = 1000L
        )
        coEvery { vaultSyncManager.pullLatestCredentials() } returns listOf(existingRemote)
        coJustRun { vaultSyncManager.pushFullVault(any()) }

        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.canSave.collect {} }
        vm.onTitleChange("GitHub")
        vm.onUsernameChange("user")
        vm.onPasswordChange("s3cr3t!")

        vm.save()

        coVerify { vaultSyncManager.pullLatestCredentials() }
        coVerify {
            vaultSyncManager.pushFullVault(
                match { list -> list.size == 2 }
            )
        }
        coVerify { localRepo.save(match { it.title == "GitHub" }) }
        job.cancel()
    }

    @Test
    fun `save does nothing when canSave is false`() = runTest {
        val vm = newVm()
        vm.save()
        coVerify(exactly = 0) { localRepo.save(any()) }
        coVerify(exactly = 0) { vaultSyncManager.pushFullVault(any()) }
    }

    @Test
    fun `save emits navEvent after saving`() = runTest {
        coEvery { vaultSyncManager.pullLatestCredentials() } returns emptyList()
        val vm = newVm()
        val canSaveJob = launch(Dispatchers.Main) { vm.canSave.collect {} }
        vm.onTitleChange("T")
        vm.onUsernameChange("U")

        var eventFired = false
        val navJob = launch(Dispatchers.Main) { vm.navEvent.collect { eventFired = true } }

        vm.save()
        assertTrue(eventFired)
        canSaveJob.cancel()
        navJob.cancel()
    }

    // ── delete ────────────────────────────────────────────────────────────────

    @Test
    fun `delete pulls vault removes credential and uploads reduced vault`() = runTest {
        val existingRemote = Credential(
            id = "id-1", title = "T", username = "U", password = "P", updatedAt = 1000L
        )
        coEvery { localRepo.getById("id-1") } returns null
        coEvery { vaultSyncManager.pullLatestCredentials() } returns listOf(existingRemote)
        coJustRun { vaultSyncManager.pushFullVault(any()) }
        coJustRun { localRepo.delete("id-1") }
        val vm = newVm("id-1")

        vm.delete()

        coVerify { vaultSyncManager.pullLatestCredentials() }
        coVerify { vaultSyncManager.pushFullVault(match { it.isEmpty() }) }
        coVerify { localRepo.delete("id-1") }
    }

    @Test
    fun `delete does nothing for a new credential`() = runTest {
        val vm = newVm()
        vm.delete()
        coVerify(exactly = 0) { localRepo.delete(any()) }
        coVerify(exactly = 0) { vaultSyncManager.pushFullVault(any()) }
    }

    // ── load ─────────────────────────────────────────────────────────────────

    @Test
    fun `loading an existing credential populates all fields`() = runTest {
        val existing = Credential(
            id = "id-1", title = "GitHub", username = "octocat",
            password = "gh_token", url = "https://github.com", notes = "personal"
        )
        coEvery { localRepo.getById("id-1") } returns existing
        val vm = newVm("id-1")

        assertEquals("GitHub",               vm.title.value)
        assertEquals("octocat",              vm.username.value)
        assertEquals("gh_token",             vm.password.value)
        assertEquals("https://github.com",   vm.url.value)
        assertEquals("personal",             vm.notes.value)
        assertFalse(vm.isLoading.value)
    }

    @Test
    fun `loading a missing id leaves fields blank`() = runTest {
        coEvery { localRepo.getById("missing") } returns null
        val vm = newVm("missing")

        assertEquals("", vm.title.value)
        assertEquals("", vm.username.value)
        assertFalse(vm.isLoading.value)
    }

    // ── generatePassword ──────────────────────────────────────────────────────

    @Test
    fun `generatePassword produces a 16-character string`() {
        val vm = newVm()
        vm.generatePassword()
        assertEquals(16, vm.password.value.length)
    }

    @Test
    fun `generatePassword produces distinct values on successive calls`() {
        val vm = newVm()
        vm.generatePassword()
        val first = vm.password.value
        vm.generatePassword()
        assertNotEquals(first, vm.password.value)
    }

    // ── grouping helpers ──────────────────────────────────────────────────────

    @Test
    fun `service argument pre-fills the title for a new login`() {
        val vm = newVm(service = "Google")
        assertEquals("Google", vm.title.value)
    }

    @Test
    fun `suggestions list existing services matching the input once each`() = runTest {
        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.serviceSuggestions.collect {} }
        vm.onTitleChange("g")
        assertEquals(listOf("GitHub", "Google"), vm.serviceSuggestions.value)
        vm.onTitleChange("google")
        assertEquals(emptyList<String>(), vm.serviceSuggestions.value)
        job.cancel()
    }

    @Test
    fun `sameServiceCount counts other logins with the same service`() = runTest {
        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.sameServiceCount.collect {} }
        vm.onTitleChange(" GOOGLE ")
        assertEquals(2, vm.sameServiceCount.value)
        job.cancel()
    }

    // ── backup codes ──────────────────────────────────────────────────────────

    private val googlePaste = "Backup codes\n1. 4821 7730\n2. 9013 5528\n3. 2276 1094"

    @Test
    fun `pasted codes go to review, then get added`() {
        val vm = newVm()
        vm.reviewCodes(googlePaste)
        assertEquals(listOf("4821 7730", "9013 5528", "2276 1094"), vm.codeReview.value!!.codes)

        vm.removeFromReview("9013 5528")
        vm.confirmReview(replace = false)

        assertEquals(listOf("4821 7730", "2276 1094"), vm.backupCodes.value.map { it.code })
        assertTrue(vm.codesUnsaved.value)
        assertEquals(null, vm.codeReview.value)
    }

    @Test
    fun `text without codes shows an error instead of a review`() {
        val vm = newVm()
        vm.reviewCodes("hello world")
        assertEquals(null, vm.codeReview.value)
        assertTrue(vm.errorMessage.value!!.contains("No backup codes"))
    }

    @Test
    fun `adding skips codes already there, replacing swaps them all`() {
        val vm = newVm()
        vm.reviewCodes("1111 2222\n3333 4444")
        vm.confirmReview(replace = false)

        vm.reviewCodes("3333-4444\n5555 6666")
        assertTrue(vm.codeReview.value!!.hasExisting)
        vm.confirmReview(replace = false)
        assertEquals(listOf("1111 2222", "3333 4444", "5555 6666"), vm.backupCodes.value.map { it.code })

        vm.reviewCodes("7777 8888\n9999 0000")
        vm.confirmReview(replace = true)
        assertEquals(listOf("7777 8888", "9999 0000"), vm.backupCodes.value.map { it.code })
    }

    @Test
    fun `save includes backup codes`() = runTest {
        coEvery { vaultSyncManager.pullLatestCredentials() } returns emptyList()
        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.canSave.collect {} }
        vm.onTitleChange("Google")
        vm.onUsernameChange("me@gmail.com")
        vm.reviewCodes(googlePaste)
        vm.confirmReview(replace = false)

        vm.save()

        coVerify { localRepo.save(match { it.backupCodes.size == 3 && it.backupCodes.none { c -> c.isUsed } }) }
        job.cancel()
    }

    @Test
    fun `marking a saved code used goes to Drive straight away`() = runTest {
        val saved = Credential(
            id = "g1", title = "Google", username = "a@gmail.com", password = "p",
            backupCodes = listOf(BackupCode("4821 7730"), BackupCode("9013 5528"))
        )
        coEvery { localRepo.getById("g1") } returns saved
        val transform = slot<(Credential) -> Credential>()
        coEvery { vaultSyncManager.updateCredential("g1", capture(transform)) } answers { transform.captured(saved) }
        val vm = newVm("g1")

        vm.copyCode("4821 7730")
        vm.setCodeUsed("4821 7730", used = true)

        verify { clipboard.copy("4821 7730", any()) }
        assertTrue(vm.backupCodes.value.first().isUsed)
        coVerify { vaultSyncManager.updateCredential("g1", any()) }
        assertTrue(transform.captured(saved).backupCodes.first { it.code == "4821 7730" }.isUsed)
        assertFalse(transform.captured(saved).backupCodes.first { it.code == "9013 5528" }.isUsed)
    }

    @Test
    fun `failed mark-used is undone`() = runTest {
        val saved = Credential(id = "g1", title = "G", username = "u", password = "p", backupCodes = listOf(BackupCode("4821 7730")))
        coEvery { localRepo.getById("g1") } returns saved
        coEvery { vaultSyncManager.updateCredential(any(), any()) } throws RuntimeException("boom")
        val vm = newVm("g1")

        vm.setCodeUsed("4821 7730", used = true)

        assertFalse(vm.backupCodes.value.first().isUsed)
        assertTrue(vm.errorMessage.value != null)
    }

    // ── passwordStrength ──────────────────────────────────────────────────────

    @Test
    fun `passwordStrength is zero for an empty password`() {
        val vm = newVm()
        assertEquals(0f, vm.passwordStrength.value)
    }

    @Test
    fun `passwordStrength is above 0_5 for a strong password`() = runTest {
        val vm = newVm()
        val job = launch(Dispatchers.Main) { vm.passwordStrength.collect {} }
        vm.onPasswordChange("Str0ng!Pass#99")
        assertTrue(vm.passwordStrength.value > 0.5f)
        job.cancel()
    }

    @Test
    fun `passwordStrength is low for a short simple password`() {
        val vm = newVm()
        vm.onPasswordChange("abc")
        assertTrue(vm.passwordStrength.value < 0.5f)
    }
}

package com.github.aashishvibhu.credentialmanagement.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every change to the vault is download → modify → upload. Two of those overlapping would both
 * start from the same download and the second upload would erase the first, so all of them
 * (saves, deletes, marking codes, password changes, background pulls) run one at a time.
 */
@Singleton
class VaultWriteLock @Inject constructor() {
    private val mutex = Mutex()

    /** Not re-entrant: don't call it again from inside [block]. */
    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}

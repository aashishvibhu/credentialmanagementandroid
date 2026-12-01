package com.github.aashishvibhu.credentialmanagement.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies secrets to the clipboard, marked sensitive (hidden from Android 13+ previews) and
 * cleared after [CLEAR_AFTER_MS] if nothing else was copied since. App-scoped so the clear
 * still happens after the screen that copied is closed.
 */
@Singleton
class SecureClipboard @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val CLEAR_AFTER_MS = 30_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var clearJob: Job? = null

    fun copy(text: String, label: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)

        // Only clear if this text is still on the clipboard, so a later copy isn't wiped early
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(CLEAR_AFTER_MS)
            val current = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
            if (current == text) clear(clipboard)
        }
    }

    // clearPrimaryClip() needs Android 9; before that, overwrite the secret with an empty clip
    private fun clear(clipboard: ClipboardManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}

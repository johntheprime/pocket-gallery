package com.pocketgallery.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.BuildConfig
import com.pocketgallery.Container
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.settings.CompressionSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class UiState(
        val blocklist: List<String> = emptyList(),
        val blocklistInput: String = "",
        val blocklistError: Boolean = false,
        val compression: CompressionSettings = CompressionSettings(),
        val confirmTrash: Boolean = false,
        val appVersion: String = BuildConfig.VERSION_NAME,
        val versionCode: Int = BuildConfig.VERSION_CODE,
    )

    private val input = MutableStateFlow("")
    private val error = MutableStateFlow(false)

    val state: StateFlow<UiState> = combine(
        repo.observeBlocklist(), input, error, repo.settings.compression,
        repo.settings.confirmTrash,
    ) { blocklist, text, err, compression, confirmTrash ->
        UiState(
            blocklist = blocklist.sorted(),
            blocklistInput = text,
            blocklistError = err,
            compression = compression,
            confirmTrash = confirmTrash,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun setInput(text: String) {
        input.value = text
        error.value = false
    }

    fun addBlocklistEntry() {
        val entry = Blocklist.normalize(input.value)
        if (entry.isBlank()) return
        viewModelScope.launch {
            val current = repo.observeBlocklist().first()
            if (entry.lowercase() in current.map { it.lowercase() }) {
                error.value = true
                return@launch
            }
            repo.setBlocklist(current + entry)
            input.value = ""
        }
    }

    fun removeBlocklistEntry(entry: String) {
        viewModelScope.launch {
            val current = repo.observeBlocklist().first()
            repo.setBlocklist(current - entry)
        }
    }

    fun setCompressionTargetKb(kb: Int) {
        viewModelScope.launch { repo.settings.setCompressionTargetKb(kb) }
    }

    fun setBackupPurgeDays(days: Int) {
        viewModelScope.launch { repo.settings.setBackupPurgeDays(days) }
    }

    fun setConfirmTrash(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setConfirmTrash(enabled) }
    }
}

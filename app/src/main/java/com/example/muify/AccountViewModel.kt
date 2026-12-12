package com.example.muify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AccountState(
    val account: AccountSnapshot? = null,
    val settings: AppSettingsInfo? = null,
    val history: List<HistoryEntry> = emptyList(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val confirmLogout: Boolean = false
)

class AccountViewModel : ViewModel() {
    private val repository = MuifyBackend.repository
    private val mutableState = MutableStateFlow(AccountState())
    val state = mutableState.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (!ServerConfig.current().connected) {
            mutableState.value = AccountState()
            return
        }
        viewModelScope.launch {
            try {
                val account = withContext(Dispatchers.IO) { repository.currentAccount() }
                mutableState.update { it.copy(account = account, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is HomeApiException && e.status == 401) {
                    mutableState.value = AccountState()
                } else if (mutableState.value.account == null) {
                    mutableState.update { it.copy(error = e.message ?: "Could not load your account.") }
                }
            }
        }
    }

    fun loadSettings() {
        viewModelScope.launch {
            mutableState.update { it.copy(loading = it.settings == null, error = null) }
            try {
                val settings = withContext(Dispatchers.IO) { repository.appSettings() }
                mutableState.update {
                    it.copy(settings = settings, account = it.account?.copy(
                        user = settings.user,
                        autoDownload = settings.autoDownload
                    ) ?: it.account, loading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(loading = false, error = e.message ?: "Could not load settings.") }
            }
        }
    }

    fun loadHistory() {
        viewModelScope.launch {
            mutableState.update { it.copy(loading = it.history.isEmpty(), error = null) }
            try {
                val history = withContext(Dispatchers.IO) { repository.listeningHistory() }
                mutableState.update { it.copy(history = history, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(loading = false, error = e.message ?: "Could not load listening history.") }
            }
        }
    }

    fun saveAccount(displayName: String, email: String) {
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, message = null, error = null) }
            try {
                val user = withContext(Dispatchers.IO) { repository.saveAccount(displayName, email) }
                mutableState.update { current ->
                    current.copy(saving = false, message = "Account updated.", account = current.account?.copy(user = user))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(saving = false, error = e.message ?: "Could not save your account.")
                }
            }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, message = null, error = null) }
            try {
                withContext(Dispatchers.IO) { repository.changePassword(currentPassword, newPassword) }
                mutableState.update { it.copy(saving = false, message = "Password updated.") }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(saving = false, error = e.message ?: "Could not update password.")
                }
            }
        }
    }

    fun uploadAvatar(imageBytes: ByteArray) {
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, message = null, error = null) }
            try {
                val user = withContext(Dispatchers.IO) { repository.uploadAvatar(imageBytes) }
                mutableState.update { current ->
                    current.copy(
                        saving = false,
                        message = "Profile picture updated.",
                        account = current.account?.copy(user = user),
                        settings = current.settings?.copy(user = user)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(saving = false, error = e.message ?: "Could not update profile picture.")
                }
            }
        }
    }

    fun saveSettings(displayName: String, autoDownload: Boolean) {
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, message = null, error = null) }
            try {
                val account = withContext(Dispatchers.IO) { repository.saveSettings(displayName, autoDownload) }
                mutableState.update { current ->
                    current.copy(
                        saving = false,
                        message = "Saved.",
                        account = account,
                        settings = current.settings?.copy(user = account.user, autoDownload = account.autoDownload)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(saving = false, error = e.message ?: "Could not save settings.") }
            }
        }
    }

    fun checkUpdate() {
        viewModelScope.launch {
            mutableState.update { it.copy(saving = true, message = null) }
            try {
                val build = withContext(Dispatchers.IO) { repository.appVersion() }
                val current = mutableState.value.settings?.build
                val note = if (current.isNullOrBlank() || current == build) {
                    "Version $build is already the latest."
                } else {
                    "Version $build is ready on the server."
                }
                mutableState.update { it.copy(saving = false, message = note) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(saving = false, error = e.message ?: "Could not check for an update.") }
            }
        }
    }

    fun askLogout() { mutableState.update { it.copy(confirmLogout = true) } }
    fun staySignedIn() { mutableState.update { it.copy(confirmLogout = false) } }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repository.logout() }
                mutableState.value = AccountState()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(error = e.message ?: "Could not log out.") }
            }
        }
    }

    fun clearMessage() { mutableState.update { it.copy(message = null, error = null) } }
}

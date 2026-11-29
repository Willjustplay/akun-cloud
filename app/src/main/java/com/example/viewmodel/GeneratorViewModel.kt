package com.example.viewmodel

import androidx.lifecycle.ViewModel
import com.example.security.Aes256Crypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class GeneratorViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(GeneratorUiState())
    val uiState: StateFlow<GeneratorUiState> = _uiState.asStateFlow()

    init {
        regenerate()
    }

    fun updateLength(length: Int) {
        _uiState.update { it.copy(length = length.coerceIn(8, 64)) }
        regenerate()
    }

    fun toggleUppercase(enabled: Boolean) {
        _uiState.update { it.copy(includeUppercase = enabled) }
        ensureAtLeastOnePool()
        regenerate()
    }

    fun toggleLowercase(enabled: Boolean) {
        _uiState.update { it.copy(includeLowercase = enabled) }
        ensureAtLeastOnePool()
        regenerate()
    }

    fun toggleDigits(enabled: Boolean) {
        _uiState.update { it.copy(includeDigits = enabled) }
        ensureAtLeastOnePool()
        regenerate()
    }

    fun toggleSymbols(enabled: Boolean) {
        _uiState.update { it.copy(includeSymbols = enabled) }
        ensureAtLeastOnePool()
        regenerate()
    }

    fun toggleExcludeAmbiguous(enabled: Boolean) {
        _uiState.update { it.copy(excludeAmbiguous = enabled) }
        regenerate()
    }

    fun regenerate() {
        val current = _uiState.value
        val password = Aes256Crypto.generatePassword(
            length = current.length,
            includeUppercase = current.includeUppercase,
            includeLowercase = current.includeLowercase,
            includeDigits = current.includeDigits,
            includeSymbols = current.includeSymbols,
            excludeAmbiguous = current.excludeAmbiguous
        )
        val strength = Aes256Crypto.evaluatePasswordStrength(password)
        val updatedHistory = if (current.generatedPassword.isNotBlank()) {
            (listOf(current.generatedPassword) + current.recentHistory).distinct().take(6)
        } else {
            current.recentHistory
        }
        _uiState.update {
            it.copy(
                generatedPassword = password,
                strength = strength,
                recentHistory = updatedHistory
            )
        }
    }

    private fun ensureAtLeastOnePool() {
        _uiState.update { state ->
            if (!state.includeUppercase && !state.includeLowercase && !state.includeDigits && !state.includeSymbols) {
                state.copy(includeLowercase = true)
            } else {
                state
            }
        }
    }
}

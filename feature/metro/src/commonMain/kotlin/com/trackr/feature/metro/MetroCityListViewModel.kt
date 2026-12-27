package com.trackr.feature.metro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.MetroRepository
import com.trackr.core.model.MetroCity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 「地铁城市」网格页：只负责拉取高德地铁城市目录（`citylist.json`）。 */
data class MetroCityListUiState(
    val cities: List<MetroCity> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null
)

class MetroCityListViewModel(
    private val repository: MetroRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MetroCityListUiState())
    val uiState: StateFlow<MetroCityListUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun retry() = load(force = true)

    private fun load(force: Boolean = false) {
        _uiState.value = _uiState.value.copy(isLoading = true, error = null)
        viewModelScope.launch {
            repository.getCities(forceRefresh = force).fold(
                onSuccess = { cities ->
                    _uiState.value = MetroCityListUiState(
                        cities = cities,
                        isLoading = false,
                        error = if (cities.isEmpty()) "暂时没有可用的地铁城市" else null
                    )
                },
                onFailure = { error ->
                    _uiState.value = MetroCityListUiState(
                        cities = emptyList(),
                        isLoading = false,
                        error = error.message ?: "加载地铁城市失败"
                    )
                }
            )
        }
    }
}

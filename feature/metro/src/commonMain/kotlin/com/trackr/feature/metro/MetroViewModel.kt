package com.trackr.feature.metro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.data.repository.MetroRepository
import com.trackr.core.data.repository.RealtimeRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.domain.math.CoordTransform
import com.trackr.core.domain.metro.MetroRoutePlanner
import com.trackr.core.model.MetroCity
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroRoutePlan
import com.trackr.core.model.MetroStation
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import com.trackr.core.model.findByCityCode
import com.trackr.core.model.findMetroCity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MetroUiState(
    val cities: List<MetroCity> = emptyList(),
    val selectedCity: MetroCity? = null,
    val network: MetroNetwork? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val selectedLineName: String? = null,
    val selectedStationName: String? = null,
    val originStationName: String? = null,
    val destinationStationName: String? = null,
    val routePlan: MetroRoutePlan? = null,
    val routeError: String? = null,
    val isCityPickerOpen: Boolean = false,
    val nearbyStops: List<NearbyStop> = emptyList(),
    val nearbyCity: TransitCity? = null,
    val isLoadingNearby: Boolean = false,
    val nearbyError: String? = null
) {
    val selectedStation: MetroStation?
        get() = selectedStationName?.let { name -> network?.stations?.firstOrNull { it.name == name } }
}

sealed interface MetroEvent {
    data object Retry : MetroEvent
    data object Refresh : MetroEvent
    data object OpenCityPicker : MetroEvent
    data object DismissCityPicker : MetroEvent
    data class SelectCity(val city: MetroCity) : MetroEvent
    data class SelectLine(val lineName: String?) : MetroEvent
    data class SelectStation(val name: String) : MetroEvent
    data object CloseStation : MetroEvent
    data class SetOrigin(val stationName: String) : MetroEvent
    data class SetDestination(val stationName: String) : MetroEvent
    data object SwapEndpoints : MetroEvent
    data object ClearRoute : MetroEvent
    data object LoadNearbyStops : MetroEvent
    data object DismissNearbyStops : MetroEvent
}

class MetroViewModel(
    private val repository: MetroRepository,
    private val settings: SettingsRepository,
    private val cityRepository: CityRepository,
    private val realtime: RealtimeRepository,
    /** 从地铁城市列表点进来时携带的 citycode；为空才按当前公交城市自动匹配。 */
    private val initialCityCode: String? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(MetroUiState())
    val uiState: StateFlow<MetroUiState> = _uiState.asStateFlow()

    private var networkJob: Job? = null
    private var nearbyJob: Job? = null

    init {
        loadCities()
    }

    fun onEvent(event: MetroEvent) {
        when (event) {
            MetroEvent.Retry -> {
                if (_uiState.value.cities.isEmpty()) loadCities() else loadNetwork(force = true)
            }
            MetroEvent.Refresh -> loadNetwork(force = true)
            MetroEvent.OpenCityPicker -> _uiState.update { it.copy(isCityPickerOpen = true) }
            MetroEvent.DismissCityPicker -> _uiState.update { it.copy(isCityPickerOpen = false) }
            is MetroEvent.SelectCity -> selectCity(event.city)
            is MetroEvent.SelectLine -> selectLine(event.lineName)
            is MetroEvent.SelectStation -> selectStation(event.name)
            MetroEvent.CloseStation -> closeStation()
            is MetroEvent.SetOrigin -> setEndpoint(origin = event.stationName)
            is MetroEvent.SetDestination -> setEndpoint(destination = event.stationName)
            MetroEvent.SwapEndpoints -> swapEndpoints()
            MetroEvent.ClearRoute -> _uiState.update {
                it.copy(originStationName = null, destinationStationName = null, routePlan = null, routeError = null)
            }
            MetroEvent.LoadNearbyStops -> loadNearbyStops()
            MetroEvent.DismissNearbyStops -> {
                nearbyJob?.cancel()
                _uiState.update { it.copy(nearbyStops = emptyList(), nearbyError = null, isLoadingNearby = false) }
            }
        }
    }

    private fun loadCities() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val result = repository.getCities()
            result.fold(
                onSuccess = { cities ->
                    val fixedCode = initialCityCode?.trim()?.takeIf { it.isNotEmpty() }
                    // 城市列表点选传高德 adcode；外部入口可能传掌上公交 citycode（010/029/02901 等），统一按城市码查找
                    val selected = if (fixedCode != null) {
                        cities.findByCityCode(fixedCode)
                    } else {
                        cities.findMetroCity(settings.selectedCity.value)
                    }
                    _uiState.update {
                        it.copy(
                            cities = cities,
                            selectedCity = selected,
                            isLoading = selected != null,
                            error = when {
                                cities.isEmpty() -> "暂时没有可用的地铁城市"
                                fixedCode != null && selected == null -> "地铁城市列表中没有与 $fixedCode 匹配的城市"
                                else -> null
                            },
                        )
                    }
                    if (selected != null) loadNetwork(selected, force = false)
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isLoading = false, error = error.message ?: "加载地铁城市失败") }
                },
            )
        }
    }

    private fun selectCity(city: MetroCity) {
        networkJob?.cancel()
        nearbyJob?.cancel()
        _uiState.update {
            it.copy(
                selectedCity = city,
                network = null,
                selectedLineName = null,
                selectedStationName = null,
                originStationName = null,
                destinationStationName = null,
                routePlan = null,
                routeError = null,
                isCityPickerOpen = false,
                nearbyStops = emptyList(),
                nearbyError = null,
                isLoadingNearby = false,
                error = null,
            )
        }
        loadNetwork(city, force = false)
    }

    private fun loadNetwork(force: Boolean) {
        val city = _uiState.value.selectedCity ?: return
        loadNetwork(city, force)
    }

    private fun loadNetwork(city: MetroCity, force: Boolean) {
        networkJob?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null) }
        networkJob = viewModelScope.launch {
            val result = repository.getNetwork(city, force)
            result.fold(
                onSuccess = { network ->
                    _uiState.update {
                        // 请求期间又换了城市：不要让旧结果盖掉新城市
                        if (it.selectedCity?.cityCode != city.cityCode) it
                        else it.copy(network = network, isLoading = false, error = null)
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        if (it.selectedCity?.cityCode != city.cityCode) it
                        else it.copy(isLoading = false, error = error.message ?: "加载地铁线网失败")
                    }
                },
            )
        }
    }

    private fun selectLine(lineName: String?) {
        val state = _uiState.value
        val next = if (lineName != null && state.selectedLineName == lineName) null else lineName
        val selectedStation = state.selectedStationName?.takeIf { name ->
            next == null || state.network?.lines?.firstOrNull { it.name == next }?.stops?.any { it.name == name } == true
        }
        if (selectedStation != state.selectedStationName) {
            nearbyJob?.cancel()
        }
        _uiState.update {
            val kept = selectedStation == it.selectedStationName
            it.copy(
                selectedLineName = next,
                selectedStationName = selectedStation,
                nearbyStops = if (kept) it.nearbyStops else emptyList(),
                nearbyError = if (kept) it.nearbyError else null,
            )
        }
    }

    private fun selectStation(name: String) {
        nearbyJob?.cancel()
        if (_uiState.value.selectedStationName == name) {
            closeStation()
            return
        }
        _uiState.update {
            it.copy(
                selectedStationName = name,
                nearbyStops = emptyList(),
                nearbyError = null,
                isLoadingNearby = false,
            )
        }
    }

    private fun closeStation() {
        nearbyJob?.cancel()
        _uiState.update {
            it.copy(
                selectedStationName = null,
                nearbyStops = emptyList(),
                nearbyError = null,
                isLoadingNearby = false,
            )
        }
    }

    private fun setEndpoint(origin: String? = null, destination: String? = null) {
        val current = _uiState.value
        _uiState.update {
            it.copy(
                originStationName = origin ?: current.originStationName,
                destinationStationName = destination ?: current.destinationStationName,
                routePlan = null,
                routeError = null,
            )
        }
        planIfReady()
    }

    private fun planIfReady() {
        val state = _uiState.value
        val origin = state.originStationName ?: return
        val destination = state.destinationStationName ?: return
        val network = state.network ?: return
        if (origin == destination) {
            _uiState.update { it.copy(routeError = "起点和终点不能是同一站", routePlan = null) }
            return
        }
        val plan = MetroRoutePlanner.plan(network, origin, destination)
        _uiState.update {
            it.copy(
                routePlan = plan,
                routeError = if (plan == null) "没有找到只坐地铁可到达的路线" else null,
            )
        }
    }

    private fun swapEndpoints() {
        val state = _uiState.value
        val origin = state.destinationStationName ?: return
        val destination = state.originStationName ?: return
        _uiState.update {
            it.copy(originStationName = origin, destinationStationName = destination, routePlan = null, routeError = null)
        }
        planIfReady()
    }

    private fun loadNearbyStops() {
        val state = _uiState.value
        val station = state.selectedStation ?: return
        val metroCity = state.selectedCity ?: return
        nearbyJob?.cancel()
        _uiState.update { it.copy(isLoadingNearby = true, nearbyError = null, nearbyStops = emptyList(), nearbyCity = null) }
        nearbyJob = viewModelScope.launch {
            val busCity = findBusCity(metroCity)
            if (busCity == null) {
                _uiState.update {
                    if (it.selectedStationName == station.name) it.copy(
                        isLoadingNearby = false,
                        nearbyError = "当前城市列表里没有「${metroCity.cityName}」，无法查附近公交站",
                    ) else it
                }
                return@launch
            }
            // 地铁线网站点坐标是高德（GCJ-02）；实时公交仓库的附近站入参是 WGS-84。
            val (wgsLat, wgsLng) = CoordTransform.gcj02ToWgs84(station.lat, station.lng)
            try {
                val result = realtime.getNearbyStops(busCity, wgsLat, wgsLng, limit = 6)
                result.fold(
                    onSuccess = { stops ->
                        _uiState.update {
                            if (it.selectedStationName == station.name) it.copy(
                                nearbyStops = stops,
                                nearbyCity = busCity,
                                isLoadingNearby = false,
                                nearbyError = if (stops.isEmpty()) "附近没有查到公交站" else null,
                            ) else it
                        }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            if (it.selectedStationName == station.name) it.copy(
                                isLoadingNearby = false,
                                nearbyError = error.message ?: "附近公交站加载失败",
                            ) else it
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    if (it.selectedStationName == station.name) it.copy(
                        isLoadingNearby = false,
                        nearbyError = e.message ?: "附近公交站加载失败",
                    ) else it
                }
            }
        }
    }

    private fun findBusCity(metroCity: MetroCity): TransitCity? {
        val active = cityRepository.activeCities.value
        val selected = settings.selectedCity.value
        return (listOfNotNull(selected) + active).firstOrNull { city ->
            city.cityName == metroCity.cityName ||
                com.trackr.core.model.ProvinceCityCatalog.cleanCityName(city.cityName) ==
                com.trackr.core.model.ProvinceCityCatalog.cleanCityName(metroCity.cityName) ||
                (city.cityCode?.take(4) == metroCity.adcode)
        }
    }
}

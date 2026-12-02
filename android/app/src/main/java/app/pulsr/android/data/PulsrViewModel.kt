package app.pulsr.android.data

import app.pulsr.android.ui.ThemeMode
import android.app.Application
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.pulsr.android.engine.ScoreEngine
import app.pulsr.android.model.BodyAgeResult
import app.pulsr.android.model.DayScores
import app.pulsr.android.model.RawDay
import app.pulsr.android.model.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

data class UiState(
    val days: List<DayScores> = emptyList(),
    val bodyAge: BodyAgeResult? = null,
    val bodyAgeHistory: List<Pair<java.time.LocalDate, Double>> = emptyList(),
    val ringStack: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val selectedIndex: Int = 0,
    val isLoading: Boolean = false,
    val loadMillis: Long = 0,
    val error: String? = null,
    val profile: UserProfile = UserProfile(),
    val onboarded: Boolean = false,
    val historyDays: Int = 90,
    val sdkStatus: Int = HealthConnectClient.SDK_UNAVAILABLE,
    val hasPermissions: Boolean = false,
    val hasHistoryPermission: Boolean = false,
    val journal: Map<String, Map<String, Boolean>> = emptyMap(),
    val diagnostics: List<HealthConnectSource.SourceStat> = emptyList(),
    val sourcePrefs: Map<String, String> = emptyMap(),
    val reflections: Map<String, Reflection> = emptyMap(),
    val weatherPlace: WeatherPlace? = null,
    val weatherMode: WeatherMode = WeatherMode.OFF,
    val weather: Weather? = null,
    val weatherError: String? = null,
) {
    val selected: DayScores? get() = days.getOrNull(selectedIndex)
    val isToday: Boolean get() = selectedIndex == days.size - 1

    /** Days up to and including the selected one, newest last. */
    fun window(count: Int): List<DayScores> {
        if (days.isEmpty()) return emptyList()
        val end = minOf(selectedIndex, days.size - 1)
        return days.subList(maxOf(0, end - count + 1), end + 1)
    }
}

class PulsrViewModel(app: Application) : AndroidViewModel(app) {
    private val profiles = ProfileStore(app)
    private val journalStore = JournalStore(app)
    private val reflectionStore = ReflectionStore(app)
    private val cache = DayCache(java.io.File(app.filesDir, "days.bin"))
    private var rawDays: List<RawDay> = emptyList()
    private val _state = MutableStateFlow(
        UiState(
            profile = profiles.load(),
            onboarded = profiles.onboarded,
            ringStack = profiles.ringStack,
            themeMode = ThemeMode.entries.getOrElse(profiles.themeMode) { ThemeMode.SYSTEM },
            historyDays = profiles.historyDays,
            sdkStatus = HealthConnectSource.status(app),
            journal = journalStore.all(),
            sourcePrefs = profiles.sourcePrefs,
            reflections = reflectionStore.all(),
            weatherPlace = profiles.weather,
            weatherMode = profiles.weatherMode,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val source: HealthConnectSource? by lazy {
        if (_state.value.sdkStatus == HealthConnectClient.SDK_AVAILABLE) HealthConnectSource(app) else null
    }

    /** Called on start and after the permission dialog returns. */
    fun refresh() {
        val src = source ?: return
        viewModelScope.launch {
            val granted = runCatching { src.grantedPermissions() }.getOrDefault(emptySet())
            val core = HealthConnectSource.permissions - androidx.health.connect.client.permission.HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
            val hasCore = granted.containsAll(core)
            _state.update {
                it.copy(
                    hasPermissions = hasCore,
                    hasHistoryPermission = androidx.health.connect.client.permission.HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted,
                )
            }
            if (granted.isNotEmpty()) load()
        }
    }

    private var lastLoad = 0L

    /** On resume: re-check permissions and reload if the data is more than 10 minutes old. */
    fun refreshIfStale() {
        if (System.currentTimeMillis() - lastLoad > 10 * 60_000) refresh()
        refreshWeather()
    }

    // MARK: Weather (opt-in)

    /** Re-fetches the current weather when it is switched on and older than 30 minutes. */
    fun refreshWeather(force: Boolean = false) {
        val mode = _state.value.weatherMode
        if (mode == WeatherMode.OFF) return
        val w = _state.value.weather
        if (!force && w != null && System.currentTimeMillis() - w.fetchedAt < 30 * 60_000) return
        viewModelScope.launch {
            val place = if (mode == WeatherMode.LOCATION) locationPlace() else _state.value.weatherPlace ?: return@launch
            runCatching { withContext(Dispatchers.IO) { WeatherClient.current(place) } }
                .onSuccess { cur -> if (!previewing) _state.update { it.copy(weather = cur, weatherError = null) } }
                .onFailure { e -> Log.w("Pulsr", "weather failed", e); _state.update { it.copy(weatherError = "Couldn't reach the weather service.") } }
        }
    }

    private var previewing = false

    /**
     * Shows [sky] instead of the real weather until the app restarts, for checking each animation:
     * `adb shell am start -n app.pulsr.android/.MainActivity --es sky RAIN --ez day false`.
     */
    fun previewWeather(sky: Sky, day: Boolean) {
        previewing = true
        val place = _state.value.weather?.place ?: "Preview"
        _state.update { it.copy(weather = Weather(sky, day, it.weather?.temperatureC ?: 18.0, place, System.currentTimeMillis())) }
    }

    /**
     * The phone's coarse location, rounded to about 1 km before it leaves the phone. Falls back to
     * Cape Town when permission is refused or no fix is available.
     */
    private suspend fun locationPlace(): WeatherPlace = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val loc = runCatching { PhoneLocation.current(ctx) }.getOrNull()
        if (loc == null) WeatherPlace.CAPE_TOWN
        else WeatherPlace(PhoneLocation.townName(ctx, loc) ?: "Your area", Math.round(loc.latitude * 100) / 100.0, Math.round(loc.longitude * 100) / 100.0)
    }

    val shouldAskLocation: Boolean get() = _state.value.weatherMode == WeatherMode.LOCATION && !profiles.askedLocation && !PhoneLocation.granted(getApplication())

    /** After the permission dialog: with or without access, show the weather (Cape Town without). */
    fun locationAnswered() {
        profiles.askedLocation = true
        refreshWeather(force = true)
    }

    fun setWeatherMode(m: WeatherMode) {
        profiles.weatherMode = m
        _state.update { it.copy(weatherMode = m, weather = null, weatherError = null) }
        refreshWeather(force = true)
    }

    /** Looks up [city] and uses it for the weather background. */
    fun setWeatherCity(city: String) {
        if (city.isBlank()) return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { WeatherClient.geocode(city) } }
                .onSuccess { place ->
                    if (place == null) _state.update { it.copy(weatherError = "No place called \"$city\" found.") }
                    else {
                        profiles.weather = place
                        profiles.weatherMode = WeatherMode.CITY
                        _state.update { it.copy(weatherPlace = place, weatherMode = WeatherMode.CITY, weatherError = null) }
                        refreshWeather(force = true)
                    }
                }
                .onFailure { _state.update { it.copy(weatherError = "Couldn't reach the weather service.") } }
        }
    }

    // MARK: Data sources and reflections

    /** Chooses which app's data to use for one record type ("" = Auto), then re-reads everything. */
    fun setSourcePref(type: String, origin: String) {
        val prefs = _state.value.sourcePrefs.toMutableMap().apply { if (origin.isEmpty()) remove(type) else put(type, origin) }
        profiles.sourcePrefs = prefs
        _state.update { it.copy(sourcePrefs = prefs) }
        reloadAll()
    }

    fun setReflection(workoutId: String, r: Reflection?) {
        reflectionStore.set(workoutId, r)
        _state.update { it.copy(reflections = reflectionStore.all()) }
    }

    fun load() {
        val src = source ?: return
        if (_state.value.isLoading) return
        lastLoad = System.currentTimeMillis()
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val t0 = System.currentTimeMillis()
            try {
                val fetched: Int
                rawDays = withContext(Dispatchers.IO) {
                    val today = LocalDate.now()
                    val first = today.minusDays(_state.value.historyDays - 1L)
                    val cached = cache.read()
                    // Re-read the last 3 days (Zepp syncs late) plus anything not cached yet.
                    val fresh = today.minusDays(2)
                    val fetchFrom = generateSequence(first) { it.plusDays(1) }.takeWhile { it < fresh }
                        .firstOrNull { it !in cached } ?: fresh
                    val loaded = src.loadDays(fetchFrom, today, _state.value.sourcePrefs)
                    fetched = loaded.size
                    val merged = cached.filterKeys { it >= first && it < fetchFrom } + loaded.associateBy { it.date }
                    cache.write(merged.values)
                    merged.values.sortedBy { it.date }
                }
                val ms = System.currentTimeMillis() - t0
                Log.i("Pulsr", "Loaded ${rawDays.size} days ($fetched from Health Connect) in $ms ms; " +
                    "hrv=${rawDays.count { it.hrv != null }} sleep=${rawDays.count { it.sleep != null }} " +
                    "rhr=${rawDays.count { it.restingHR != null }} hrMinutes=${rawDays.sumOf { it.heartRate.size }}")
                _state.update { it.copy(error = null, loadMillis = ms) }
                rescore(selectLast = true)
            } catch (e: Exception) {
                Log.e("Pulsr", "load failed", e)
                _state.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    private suspend fun rescore(selectLast: Boolean = false) {
        if (rawDays.isEmpty()) return
        val profile = _state.value.profile
        val scored = withContext(Dispatchers.Default) { ScoreEngine.score(rawDays, profile) }
        val bodyAge = ScoreEngine.bodyAge(scored, profile)
        _state.update {
            it.copy(
                days = scored,
                bodyAge = bodyAge,
                bodyAgeHistory = ScoreEngine.bodyAgeHistory(scored, profile),
                selectedIndex = if (selectLast) scored.size - 1 else it.selectedIndex.coerceIn(0, scored.size - 1),
            )
        }
    }

    fun loadDiagnostics() {
        val src = source ?: return
        viewModelScope.launch {
            val d = withContext(Dispatchers.IO) { src.diagnostics() }
            d.map { it.origin }.distinct().forEach { Log.i("Pulsr", "Health Connect source: $it") }
            _state.update { it.copy(diagnostics = d) }
        }
    }

    fun step(delta: Int) = _state.update {
        it.copy(selectedIndex = (it.selectedIndex + delta).coerceIn(0, maxOf(it.days.size - 1, 0)))
    }

    fun select(index: Int) = _state.update { it.copy(selectedIndex = index.coerceIn(0, maxOf(it.days.size - 1, 0))) }

    fun updateProfile(p: UserProfile) {
        profiles.save(p)
        _state.update { it.copy(profile = p) }
        viewModelScope.launch { rescore() }
    }

    /** Drops the cache and re-reads the whole history from Health Connect. */
    fun reloadAll() {
        cache.clear()
        load()
    }

    fun setHistoryDays(n: Int) {
        profiles.historyDays = n
        _state.update { it.copy(historyDays = n) }
        load()
    }

    fun setTheme(m: ThemeMode) {
        profiles.themeMode = m.ordinal
        _state.update { it.copy(themeMode = m) }
    }

    fun toggleRingStyle() {
        profiles.ringStack = !profiles.ringStack
        _state.update { it.copy(ringStack = profiles.ringStack) }
    }

    fun finishOnboarding() {
        profiles.onboarded = true
        _state.update { it.copy(onboarded = true) }
    }

    fun setJournal(behavior: String, value: Boolean?) {
        val date = _state.value.selected?.date ?: java.time.LocalDate.now()
        journalStore.set(behavior, date, value)
        _state.update { it.copy(journal = journalStore.all()) }
    }
}

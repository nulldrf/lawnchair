package app.lawnchair.data.wallpaper.model

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lawnchair.data.wallpaper.Wallpaper
import app.lawnchair.data.wallpaper.service.WallpaperService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class WallpaperViewModel(application: Application) : AndroidViewModel(application) {
    private val wallpaperService = WallpaperService.INSTANCE.get(application)

    private val _wallpapers = MutableStateFlow(wallpaperService.topWallpapers.value)
    val wallpapers: StateFlow<List<Wallpaper>> = _wallpapers.asStateFlow()

    private val _isLoaded = MutableStateFlow(wallpaperService.isLoaded.value)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    init {
        wallpaperService.ensureInitialized()
        viewModelScope.launch {
            wallpaperService.topWallpapers.collect { list ->
                _wallpapers.value = list
            }
        }
        viewModelScope.launch {
            wallpaperService.isLoaded.collect { loaded ->
                _isLoaded.value = loaded
            }
        }
    }

    fun seedWallpapers(initialWallpapers: List<Wallpaper>) {
        _wallpapers.value = initialWallpapers
        _isLoaded.value = true
    }

    suspend fun updateWallpaperRank(wallpaper: Wallpaper) {
        wallpaperService.updateWallpaperRank(wallpaper)
    }

    fun cleanup() = Unit
}

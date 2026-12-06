package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FlowPreferences
import com.example.engine.CapabilitiesDetector
import com.example.engine.VideoConverter
import com.example.model.BitrateOption
import com.example.model.ConversionProgress
import com.example.model.DeviceCapabilities
import com.example.model.OutputSize
import com.example.model.QualityPreset
import com.example.model.VideoCodecOption
import com.example.model.VideoMetadata
import com.example.model.WorkflowStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class MainTab(val label: String) {
    CONVERT("Convert"),
    LIVE_PLAY("Live Play"),
    WORKFLOW("Workflow")
}

data class FlowUiState(
    val showSplash: Boolean = true,
    val selectedTab: MainTab = MainTab.CONVERT,
    val capabilities: DeviceCapabilities? = null,
    val isProbingCapabilities: Boolean = true,
    val selectedVideo: VideoMetadata? = null,
    val isInspectingVideo: Boolean = false,
    val targetFps: Int = 60,
    val isCustomFps: Boolean = false,
    val customFps: Int = 75,
    val qualityPreset: QualityPreset = QualityPreset.BALANCED,
    val outputSize: OutputSize = OutputSize.ORIGINAL,
    val codec: VideoCodecOption = VideoCodecOption.H264,
    val bitrateOption: BitrateOption = BitrateOption.AUTO,
    val allow144AnyDevice: Boolean = false,
    val burnWatermark: Boolean = false,
    val isConverting: Boolean = false,
    val conversionProgress: ConversionProgress = ConversionProgress(),
    val exportedFile: File? = null,
    val savedMoviesUri: Uri? = null,
    val isSavingToMovies: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null
)

class FlowFrameViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = FlowPreferences(application.applicationContext)
    private val _uiState = MutableStateFlow(FlowUiState())
    val uiState: StateFlow<FlowUiState> = _uiState.asStateFlow()

    private var conversionJob: Job? = null

    init {
        viewModelScope.launch {
            delay(1_800L)
            _uiState.update { it.copy(showSplash = false) }
        }
        viewModelScope.launch {
            prefs.allow144AnyDevice.collect { allow ->
                _uiState.update { state ->
                    val fallbackFps = if (!allow && state.targetFps == 144 && state.capabilities?.supportsNative144Hz != true) {
                        120
                    } else state.targetFps
                    state.copy(allow144AnyDevice = allow, targetFps = fallbackFps)
                }
            }
        }
        viewModelScope.launch {
            prefs.burnWatermark.collect { burn ->
                _uiState.update { it.copy(burnWatermark = burn) }
            }
        }
        refreshCapabilities()
    }

    fun refreshCapabilities() {
        viewModelScope.launch {
            _uiState.update { it.copy(isProbingCapabilities = true) }
            runCatching {
                CapabilitiesDetector.detect(getApplication())
            }.onSuccess { caps ->
                _uiState.update { it.copy(capabilities = caps, isProbingCapabilities = false) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isProbingCapabilities = false,
                        errorMessage = "Device capability check failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun onVideoSelected(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingVideo = true,
                    errorMessage = null,
                    statusBanner = null,
                    exportedFile = null,
                    savedMoviesUri = null
                )
            }
            runCatching {
                VideoConverter.inspectVideo(getApplication(), uri)
            }.onSuccess { meta ->
                val suggestedFps = when {
                    meta.sourceFps >= 55f -> 120
                    else -> 60
                }
                _uiState.update {
                    it.copy(
                        selectedVideo = meta,
                        isInspectingVideo = false,
                        targetFps = if (it.isCustomFps) it.customFps else suggestedFps,
                        conversionProgress = ConversionProgress(stage = WorkflowStage.LOAD, progress = 0f)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInspectingVideo = false,
                        errorMessage = "Could not read video metadata: ${err.localizedMessage ?: "Unsupported file"}"
                    )
                }
            }
        }
    }

    fun selectPresetFps(fps: Int) {
        val state = _uiState.value
        if (fps == 144 && !state.allow144AnyDevice && state.capabilities?.supportsNative144Hz != true) {
            _uiState.update {
                it.copy(
                    errorMessage = "144 fps requires a 140+ Hz display (detected ${state.capabilities?.effectiveRefreshHz?.toInt() ?: 60} Hz). Enable \"Allow 144 on any device\" to unlock it."
                )
            }
            return
        }
        _uiState.update {
            it.copy(isCustomFps = false, targetFps = fps, errorMessage = null)
        }
    }

    fun selectCustomFpsMode() {
        _uiState.update {
            it.copy(isCustomFps = true, targetFps = it.customFps.coerceIn(24, 240), errorMessage = null)
        }
    }

    fun setCustomFps(fps: Int) {
        val clamped = fps.coerceIn(24, 240)
        _uiState.update {
            it.copy(customFps = clamped, targetFps = clamped, isCustomFps = true)
        }
    }

    fun setQualityPreset(preset: QualityPreset) {
        _uiState.update { it.copy(qualityPreset = preset) }
    }

    fun setOutputSize(size: OutputSize) {
        _uiState.update { it.copy(outputSize = size, errorMessage = null) }
    }

    fun setCodec(codec: VideoCodecOption) {
        _uiState.update { it.copy(codec = codec, errorMessage = null) }
    }

    fun setBitrateOption(option: BitrateOption) {
        _uiState.update { it.copy(bitrateOption = option) }
    }

    fun setAllow144AnyDevice(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setAllow144AnyDevice(enabled)
        }
    }

    fun setBurnWatermark(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setBurnWatermark(enabled)
        }
    }

    fun startConversion() {
        val state = _uiState.value
        val video = state.selectedVideo ?: run {
            _uiState.update { it.copy(errorMessage = "Pick a video first before starting interpolation.") }
            return
        }
        if (state.isConverting) return

        conversionJob?.cancel()
        conversionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConverting = true,
                    exportedFile = null,
                    savedMoviesUri = null,
                    errorMessage = null,
                    statusBanner = null,
                    conversionProgress = ConversionProgress(
                        stage = WorkflowStage.LOAD,
                        progress = 0.01f,
                        statusDetail = "Preparing GPU interpolation pipeline..."
                    )
                )
            }
            try {
                val outFile = VideoConverter.convertVideo(
                    context = getApplication(),
                    metadata = video,
                    targetFps = state.targetFps,
                    preset = state.qualityPreset,
                    outputSize = state.outputSize,
                    codec = state.codec,
                    bitrateOption = state.bitrateOption,
                    burnWatermark = state.burnWatermark,
                    onProgress = { prog ->
                        _uiState.update { it.copy(conversionProgress = prog) }
                    }
                )
                _uiState.update {
                    it.copy(
                        isConverting = false,
                        exportedFile = outFile,
                        statusBanner = "Interpolated MP4 ready (${state.targetFps} fps)."
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isConverting = false,
                        conversionProgress = ConversionProgress(
                            stage = WorkflowStage.LOAD,
                            progress = 0f,
                            statusDetail = "Conversion cancelled."
                        ),
                        statusBanner = "Conversion cancelled."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isConverting = false,
                        errorMessage = t.localizedMessage ?: "Conversion failed. Try lowering output size or target FPS."
                    )
                }
            }
        }
    }

    fun cancelConversion() {
        conversionJob?.cancel()
        conversionJob = null
    }

    fun saveToMovies() {
        val file = _uiState.value.exportedFile ?: return
        if (_uiState.value.isSavingToMovies) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingToMovies = true, errorMessage = null) }
            runCatching {
                VideoConverter.saveToMovies(getApplication(), file)
            }.onSuccess { uri ->
                _uiState.update {
                    it.copy(
                        isSavingToMovies = false,
                        savedMoviesUri = uri,
                        statusBanner = "Saved to Movies/FlowFrame/${file.name}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingToMovies = false,
                        errorMessage = "Save failed: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        conversionJob?.cancel()
        super.onCleared()
    }
}

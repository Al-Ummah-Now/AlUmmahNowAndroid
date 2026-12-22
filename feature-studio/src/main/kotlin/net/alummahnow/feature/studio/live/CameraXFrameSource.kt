package net.alummahnow.feature.studio.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Display
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.Observer
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog

/**
 * Android capture source using CameraX ([Preview] + [ImageAnalysis]) and [AudioRecord].
 *
 * Uses its own [LifecycleOwner] so capture stays alive when the app leaves the screen while [LiveBroadcastService]
 * holds the foreground camera|microphone service. Monitors camera loss ([CameraState]), audio focus, and Android 10+
 * microphone silencing so interruptions pause encoding without ending the stream.
 */
class CameraXFrameSource(
    context: Context
) : LiveFrameSource {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val lifecycleOwner = LiveCameraLifecycleOwner()

    @Volatile
    private var eventCallback: ((LiveSourceEvent) -> Unit)? = null

    @Volatile
    private var previewSurfaceProvider: Preview.SurfaceProvider? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var analysisExecutor: ExecutorService? = null
    private var cameraStateObserver: Observer<CameraState>? = null
    private var isCameraInterrupted = false
    private var isAudioInterrupted = false

    private var selectedCameraId: String? = null
    private var selectedMicId: String? = null
    private var torchEnabled = false

    private val audioRunning = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    private var focusRequest: AudioFocusRequest? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    /** Attaches or detaches the UI's CameraX [Preview.SurfaceProvider] without disturbing the active stream. */
    fun setPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) {
        previewSurfaceProvider = provider
        mainHandler.post { previewUseCase?.surfaceProvider = provider }
    }

    override suspend fun start(onEvent: (LiveSourceEvent) -> Unit) {
        checkPermissions()
        eventCallback = onEvent
        isCameraInterrupted = false
        isAudioInterrupted = false

        val provider = withContext(Dispatchers.Main) {
            lifecycleOwner.start()
            ProcessCameraProvider.getInstance(appContext).await()
        }
        cameraProvider = provider

        val available = availableCameras(provider)
        if (available.isEmpty()) {
            stop()
            throw LiveSourceException(LiveSourceFailure.NoCamera)
        }
        if (selectedCameraId == null || available.none { it.id == selectedCameraId }) {
            selectedCameraId = available.first().id
        }

        withContext(Dispatchers.Main) {
            bindCameraLocked(provider, selectedCameraId!!)
        }
        try {
            startAudioCapture()
        } catch (error: LiveSourceException) {
            stop()
            throw error
        }
        requestAudioFocus()
    }

    override suspend fun stop() {
        stopAudioCapture()
        abandonAudioFocus()
        withContext(Dispatchers.Main) {
            unbindCameraLocked()
            lifecycleOwner.stop()
        }
        analysisExecutor?.shutdown()
        analysisExecutor = null
        eventCallback = null
        torchEnabled = false
    }

    override suspend fun lockOrientation(): Boolean {
        return isDisplayUpright()
    }

    override suspend fun cameras(): List<LiveDevice> {
        val provider = cameraProvider ?: return emptyList()
        return withContext(Dispatchers.Main) { availableCameras(provider) }
    }

    override suspend fun microphones(): List<LiveDevice> {
        val inputs = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS).orEmpty()
        return inputs
            .filter { it.isSource }
            .distinctBy { it.id }
            .map { device ->
                val kind = microphoneKind(device.type)
                // The built-in microphone's product name is the phone's model
                val name = device.productName?.toString()?.takeIf { it.isNotBlank() && kind != LiveDeviceKind.BUILT_IN_MICROPHONE }
                LiveDevice(id = device.id.toString(), name = name, kind = kind)
            }
    }

    override suspend fun currentCamera(): LiveDevice? = cameras().firstOrNull { it.id == selectedCameraId }

    override suspend fun currentMicrophone(): LiveDevice? {
        val all = microphones()
        return all.firstOrNull { it.id == selectedMicId } ?: all.firstOrNull()
    }

    override suspend fun selectCamera(id: String) {
        val provider = cameraProvider ?: return
        if (id == selectedCameraId) return
        val previous = selectedCameraId
        torchEnabled = false
        withContext(Dispatchers.Main) {
            try {
                bindCameraLocked(provider, id)
                selectedCameraId = id
            } catch (error: IllegalArgumentException) {
                // CameraX has let go of the camera in use by now: take it back
                previous?.let { bindCameraLocked(provider, it) }
                throw error
            }
        }
    }

    override suspend fun selectMicrophone(id: String) {
        if (id == selectedMicId) return
        val previous = selectedMicId
        selectedMicId = id
        if (!audioRunning.get()) return
        stopAudioCapture()
        try {
            startAudioCapture()
        } catch (error: LiveSourceException) {
            selectedMicId = previous
            startAudioCapture()
            throw error
        }
    }

    override suspend fun hasTorch(): Boolean = withContext(Dispatchers.Main) {
        boundCamera?.cameraInfo?.hasFlashUnit() == true
    }

    override suspend fun setTorchEnabled(enabled: Boolean): Boolean = withContext(Dispatchers.Main) {
        val camera = boundCamera ?: return@withContext false
        if (!camera.cameraInfo.hasFlashUnit()) return@withContext false
        runCatching { camera.cameraControl.enableTorch(enabled).await() }
            .onSuccess { torchEnabled = enabled }
            .isSuccess
    }

    private fun checkPermissions() {
        val hasCamera = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCamera) throw LiveSourceException(LiveSourceFailure.CameraDenied)
        val hasMic = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) throw LiveSourceException(LiveSourceFailure.MicrophoneDenied)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun availableCameras(provider: ProcessCameraProvider): List<LiveDevice> =
        provider.availableCameraInfos.mapNotNull { info ->
            val id = runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull() ?: return@mapNotNull null
            val kind = when (info.lensFacing) {
                CameraSelector.LENS_FACING_BACK -> LiveDeviceKind.BACK_CAMERA
                CameraSelector.LENS_FACING_FRONT -> LiveDeviceKind.FRONT_CAMERA
                else -> LiveDeviceKind.OTHER
            }
            LiveDevice(id = id, name = null, kind = kind)
        }.sortedBy { it.kind }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun selectorFor(cameraId: String): CameraSelector = CameraSelector.Builder()
        .addCameraFilter { infos ->
            infos.filter { info -> runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull() == cameraId }
        }
        .build()

    private fun bindCameraLocked(provider: ProcessCameraProvider, cameraId: String) {
        unbindCameraLocked()
        // In the sensor's own direction, which is landscape however the device is held
        val targetSize = Size(1280, 720)
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(targetSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .also { it.surfaceProvider = previewSurfaceProvider }

        val executor = analysisExecutor ?: Executors.newSingleThreadExecutor { r ->
            Thread(r, "aun-live-camera").apply { isDaemon = true }
        }.also { analysisExecutor = it }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .setOutputImageRotationEnabled(true)
            .build()
            .also { useCase ->
                useCase.setAnalyzer(executor) { proxy -> deliverFrame(proxy) }
            }

        val camera = provider.bindToLifecycle(lifecycleOwner, selectorFor(cameraId), preview, analysis)
        previewUseCase = preview
        analysisUseCase = analysis
        boundCamera = camera

        val observer = Observer<CameraState> { state -> handleCameraState(state) }
        cameraStateObserver = observer
        camera.cameraInfo.cameraState.observe(lifecycleOwner, observer)
    }

    private fun unbindCameraLocked() {
        cameraStateObserver?.let { obs -> boundCamera?.cameraInfo?.cameraState?.removeObserver(obs) }
        cameraStateObserver = null
        analysisUseCase?.clearAnalyzer()
        previewUseCase?.surfaceProvider = null
        cameraProvider?.unbindAll()
        boundCamera = null
        previewUseCase = null
        analysisUseCase = null
    }

    private fun handleCameraState(state: CameraState) {
        val error = state.error
        if (error != null) {
            AunLog.w("studio.live", "camera state error", "code" to error.code, "type" to error.type.name)
            if (error.type == CameraState.ErrorType.CRITICAL) {
                eventCallback?.invoke(LiveSourceEvent.Failed(LiveSourceFailure.System(error.code)))
            } else {
                val reason = when (error.code) {
                    CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE ->
                        LiveInterruption.IN_USE_ELSEWHERE
                    else -> LiveInterruption.CAMERA_UNAVAILABLE
                }
                isCameraInterrupted = true
                eventCallback?.invoke(LiveSourceEvent.Interrupted(reason))
            }
            return
        }
        if (state.type == CameraState.Type.OPEN && isCameraInterrupted) {
            isCameraInterrupted = false
            if (!isAudioInterrupted) {
                eventCallback?.invoke(LiveSourceEvent.Resumed)
            }
        }
    }

    private fun deliverFrame(proxy: ImageProxy) {
        try {
            val callback = eventCallback ?: return
            val timestampNs =
                cameraTimeOnAudioClock(proxy.imageInfo.timestamp, System.nanoTime(), SystemClock.elapsedRealtimeNanos())
            val yPlane = proxy.planes[0]
            val uPlane = proxy.planes[1]
            val vPlane = proxy.planes[2]
            val frame = LiveVideoFrame(
                width = proxy.width,
                height = proxy.height,
                rotationDegrees = proxy.imageInfo.rotationDegrees,
                timestampNs = timestampNs,
                y = copyPlane(yPlane.buffer),
                u = copyPlane(uPlane.buffer),
                v = copyPlane(vPlane.buffer),
                yRowStride = yPlane.rowStride,
                uvRowStride = uPlane.rowStride,
                uvPixelStride = uPlane.pixelStride
            )
            callback(LiveSourceEvent.Video(frame))
        } finally {
            proxy.close()
        }
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({ focusChange -> handleAudioFocusChange(focusChange) }, mainHandler)
            .build()
        focusRequest = request
        manager.requestAudioFocus(request)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cb = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    val sessionId = audioRecord?.audioSessionId ?: return
                    val mine = configs.firstOrNull { it.clientAudioSessionId == sessionId } ?: return
                    setAudioInterrupted(mine.isClientSilenced)
                }
            }
            recordingCallback = cb
            manager.registerAudioRecordingCallback(cb, mainHandler)
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        focusRequest = null
        recordingCallback?.let { manager.unregisterAudioRecordingCallback(it) }
        recordingCallback = null
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            // A call. After AUDIOFOCUS_LOSS (another app plays something) no gain follows and the microphone still works.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> setAudioInterrupted(true)
            AudioManager.AUDIOFOCUS_GAIN -> setAudioInterrupted(false)
        }
    }

    private fun setAudioInterrupted(interrupted: Boolean) {
        if (interrupted == isAudioInterrupted) return
        isAudioInterrupted = interrupted
        if (interrupted) {
            eventCallback?.invoke(LiveSourceEvent.Interrupted(LiveInterruption.IN_USE_ELSEWHERE))
        } else if (!isCameraInterrupted) {
            eventCallback?.invoke(LiveSourceEvent.Resumed)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openMicrophone(bufferBytes: Int): AudioRecord = AudioRecord.Builder()
        .setAudioSource(MediaRecorder.AudioSource.MIC)
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(LiveFormat.AUDIO_SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
        )
        .setBufferSizeInBytes(bufferBytes)
        .build()

    @SuppressLint("MissingPermission")
    private fun startAudioCapture() {
        val minBuf = AudioRecord.getMinBufferSize(
            LiveFormat.AUDIO_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            AunLog.w("studio.live", "audio record buffer size invalid", "size" to minBuf)
            throw LiveSourceException(LiveSourceFailure.NoMicrophone)
        }
        val bufferBytes = maxOf(minBuf * 2, Fmp4Muxer.AAC_FRAME_SAMPLES * 4)
        val record = try {
            openMicrophone(bufferBytes)
        } catch (error: UnsupportedOperationException) {
            AunLog.w("studio.live", "audio record refused", "type" to error.javaClass.simpleName)
            throw LiveSourceException(LiveSourceFailure.NoMicrophone)
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            AunLog.w("studio.live", "audio record failed to initialize")
            throw LiveSourceException(LiveSourceFailure.NoMicrophone)
        }

        selectedMicId?.toIntOrNull()?.let { targetId ->
            val preferred = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                ?.firstOrNull { it.id == targetId }
            if (preferred != null) record.preferredDevice = preferred
        }

        try {
            record.startRecording()
        } catch (error: IllegalStateException) {
            record.release()
            AunLog.w("studio.live", "audio record did not start", "type" to error.javaClass.simpleName)
            throw LiveSourceException(LiveSourceFailure.NoMicrophone)
        }
        audioRecord = record
        audioRunning.set(true)

        val thread = Thread({ readAudioLoop(record) }, "aun-live-audio").apply { isDaemon = true }
        audioThread = thread
        thread.start()
    }

    private fun readAudioLoop(record: AudioRecord) {
        val chunk = ShortArray(Fmp4Muxer.AAC_FRAME_SAMPLES)
        while (audioRunning.get()) {
            val read = record.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
            if (read > 0) {
                val copy = if (read == chunk.size) chunk.copyOf() else chunk.copyOfRange(0, read)
                eventCallback?.invoke(
                    LiveSourceEvent.Audio(
                        LiveAudioFrame(
                            pcm16 = copy,
                            sampleRate = LiveFormat.AUDIO_SAMPLE_RATE,
                            channelCount = 1,
                            // When the first of these samples was heard
                            timestampNs = System.nanoTime() - read * NANOS_PER_SECOND / LiveFormat.AUDIO_SAMPLE_RATE
                        )
                    )
                )
            } else if (read < 0) {
                AunLog.w("studio.live", "audio read error", "code" to read)
                mainHandler.postDelayed({ reopenMicrophone(record) }, MICROPHONE_RETRY_MS)
                break
            }
        }
    }

    /** The microphone went away on air, such as a headset pulled out: go on with the one there is. */
    private fun reopenMicrophone(lost: AudioRecord) {
        if (!audioRunning.get() || audioRecord !== lost) return
        stopAudioCapture()
        try {
            startAudioCapture()
        } catch (error: LiveSourceException) {
            eventCallback?.invoke(LiveSourceEvent.Failed(error.failure))
        }
    }

    private fun stopAudioCapture() {
        audioRunning.set(false)
        runCatching { audioRecord?.stop() }
        audioThread?.join(500L)
        audioThread = null
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    private fun isDisplayUpright(): Boolean {
        // The size as it is held now: a tablet's rotation 0 is often landscape
        val size = Point()
        @Suppress("DEPRECATION")
        appContext.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealSize(size)
        return size.y >= size.x
    }

    private fun copyPlane(buffer: ByteBuffer): ByteArray {
        val dup = buffer.duplicate()
        dup.rewind()
        val bytes = ByteArray(dup.remaining())
        dup.get(bytes)
        return bytes
    }

    private fun microphoneKind(type: Int): LiveDeviceKind = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> LiveDeviceKind.BUILT_IN_MICROPHONE
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> LiveDeviceKind.HEADSET
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> LiveDeviceKind.BLUETOOTH
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> LiveDeviceKind.USB
        else -> LiveDeviceKind.OTHER
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val MICROPHONE_RETRY_MS = 500L
    }
}

/** Dedicated [LifecycleOwner] so CameraX stays bound while [LiveBroadcastService] runs in the background. */
private class LiveCameraLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    fun start() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) {
            registry.currentState = Lifecycle.State.CREATED
        }
    }
}

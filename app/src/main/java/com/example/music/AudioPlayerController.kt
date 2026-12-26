package com.example.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import com.example.diagnostics.DiagnosticLogger
import com.example.models.AudioEqMath
import com.example.models.AudioEqSettings
import com.example.models.AudioTrack
import com.example.models.EqualizerUiState
import com.example.models.LauncherSettings
import com.example.models.PlayerState
import com.example.models.RepeatMode
import com.example.models.ResourceState
import com.example.storage.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

interface AudioPlayerController {
    val playerState: StateFlow<PlayerState>
    val equalizerState: StateFlow<EqualizerUiState>
    fun setQueue(tracks: List<AudioTrack>, startTrack: AudioTrack? = null, initialPositionMs: Long = 0L, autoPlay: Boolean = false)
    fun playTrack(track: AudioTrack, startPositionMs: Long = 0L)
    fun togglePlayPause()
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun nextTrack()
    fun previousTrack()
    fun cycleRepeatMode()
    fun setVolume(volume: Float)
    fun toggleMute()
    fun applyEqSettings(eqSettings: AudioEqSettings)
    fun setAppInBackground(inBackground: Boolean)
    fun onScreenInteractiveCheck()
    fun clearErrorBanner()
    fun release()
}

class AndroidMediaPlayerController(
    private val context: Context,
    private val libraryRepository: MusicLibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val logger: DiagnosticLogger,
    private val onPlaybackServiceSignal: (Boolean, AudioTrack?) -> Unit
) : AudioPlayerController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioFxController = AndroidAudioFxController(logger)

    private val _playerState = MutableStateFlow(PlayerState())
    override val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    override val equalizerState: StateFlow<EqualizerUiState> = audioFxController.uiState

    private var mediaPlayer: MediaPlayer? = null
    private var outgoingPlayer: MediaPlayer? = null
    private var preparingCrossfadePlayer: MediaPlayer? = null
    private var crossfadeJob: Job? = null
    private var isCrossfading = false
    private var isDucking = false
    private var incomingFadeFactor = 1f
    private var outgoingFadeFactor = 0f
    private var crossfadeSeconds: Int = LauncherSettings.DEFAULT_CROSSFADE_SECONDS
    private var lastSyncedEq: AudioEqSettings? = null
    private var settingsObserverJob: Job? = null
    private var pendingScreenResumeJob: Job? = null

    private val screenResumeCoordinator = ScreenPowerResumeCoordinator()
    private val screenPowerMonitor = ScreenPowerMonitor(
        context = context,
        onScreenOff = { handleScreenOff() },
        onScreenOn = { handleScreenOn() }
    )

    private var progressJob: Job? = null
    private var persistJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var lastPersistTick = 0L
    @Volatile
    private var isBackgroundMode = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                isDucking = true
                applyEffectiveVolume()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                isDucking = false
                applyEffectiveVolume()
            }
        }
    }

    init {
        screenPowerMonitor.register()
        settingsObserverJob = scope.launch {
            settingsRepository.settings.collect { cfg ->
                crossfadeSeconds = cfg.crossfadeSeconds.coerceIn(
                    LauncherSettings.MIN_CROSSFADE_SECONDS,
                    LauncherSettings.MAX_CROSSFADE_SECONDS
                )
                if (lastSyncedEq != cfg.eqSettings) {
                    lastSyncedEq = cfg.eqSettings
                    audioFxController.updateSettings(cfg.eqSettings)
                    applyEffectiveVolume()
                }
            }
        }
    }

    override fun setAppInBackground(inBackground: Boolean) {
        if (isBackgroundMode == inBackground) return
        isBackgroundMode = inBackground
        if (!inBackground) {
            val mp = mediaPlayer
            val state = _playerState.value
            if (mp != null && state.isPlaying) {
                val livePos = runCatching { mp.currentPosition.toLong() }
                    .getOrDefault(state.positionMs)
                    .coerceIn(0L, state.durationMs.coerceAtLeast(1L))
                _playerState.update { it.copy(positionMs = livePos) }
                startProgressLoop()
            }
        }
    }

    override fun onScreenInteractiveCheck() {
        if (screenPowerMonitor.isScreenInteractive() && screenResumeCoordinator.pausedByScreenOff) {
            handleScreenOn()
        }
    }

    private fun handleScreenOff() {
        pendingScreenResumeJob?.cancel()
        val state = _playerState.value
        val wasActive = state.isPlaying || isCrossfading || preparingCrossfadePlayer != null
        val livePos = runCatching { mediaPlayer?.currentPosition?.toLong() }
            .getOrNull()
            ?.takeIf { it >= 0L }
            ?: state.positionMs

        val shouldPause = screenResumeCoordinator.onScreenOff(
            isCurrentlyPlaying = wasActive,
            trackPath = state.currentTrack?.filePath,
            positionMs = livePos
        )
        if (!shouldPause) return

        logger.info("AudioPlayer", "Tela desligada: pausando em ${livePos} ms para retomada exata.")
        cancelCrossfade()
        runCatching {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        }
        progressJob?.cancel()
        _playerState.update { it.copy(isPlaying = false, positionMs = livePos) }
        onPlaybackServiceSignal(false, state.currentTrack)
        persistNow()
    }

    private fun handleScreenOn() {
        val target = screenResumeCoordinator.consumeResumeTargetOnScreenOn() ?: return
        pendingScreenResumeJob?.cancel()
        pendingScreenResumeJob = scope.launch {
            delay(220L)
            if (!screenPowerMonitor.isScreenInteractive()) {
                screenResumeCoordinator.onScreenOff(true, target.trackPath, target.positionMs)
                return@launch
            }
            val state = _playerState.value
            if (state.isPlaying) return@launch

            val trackToResume = state.currentTrack?.takeIf { it.filePath == target.trackPath }
                ?: state.queue.firstOrNull { it.filePath == target.trackPath }
                ?: return@launch

            logger.info("AudioPlayer", "Tela religada: retomando ${trackToResume.title} em ${target.positionMs} ms.")
            if (mediaPlayer != null && state.currentTrack?.filePath == trackToResume.filePath) {
                runCatching { mediaPlayer?.seekTo(target.positionMs.toInt()) }
                _playerState.update { it.copy(positionMs = target.positionMs) }
                resume()
            } else {
                playTrack(trackToResume, target.positionMs)
            }
        }
    }

    override fun applyEqSettings(eqSettings: AudioEqSettings) {
        val normalized = eqSettings.normalized()
        lastSyncedEq = normalized
        audioFxController.updateSettings(normalized)
        applyEffectiveVolume()
    }

    override fun setQueue(
        tracks: List<AudioTrack>,
        startTrack: AudioTrack?,
        initialPositionMs: Long,
        autoPlay: Boolean
    ) {
        if (tracks.isEmpty()) {
            screenResumeCoordinator.clearPendingResume()
            pendingScreenResumeJob?.cancel()
            cancelCrossfade()
            releasePlayer()
            _playerState.update {
                it.copy(
                    currentTrack = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    queue = emptyList(),
                    status = ResourceState.Empty("Nenhuma música disponível na fila")
                )
            }
            onPlaybackServiceSignal(false, null)
            return
        }

        val chosen = startTrack ?: _playerState.value.currentTrack?.let { current ->
            tracks.firstOrNull { it.filePath == current.filePath }
        } ?: tracks.first()

        val safePosition = initialPositionMs.coerceIn(0L, chosen.durationMs.coerceAtLeast(1L))

        _playerState.update {
            it.copy(
                queue = tracks,
                currentTrack = chosen,
                durationMs = chosen.durationMs,
                positionMs = safePosition,
                status = ResourceState.Ready(Unit)
            )
        }

        if (autoPlay) {
            playTrack(chosen, safePosition)
        }
    }

    override fun playTrack(track: AudioTrack, startPositionMs: Long) {
        screenResumeCoordinator.clearPendingResume()
        pendingScreenResumeJob?.cancel()
        if (track.isCorrupted) {
            handleCorruptedTrack(track, "Arquivo de áudio corrompido ou ilegível")
            return
        }

        if (!requestAudioFocus()) {
            logger.warn("AudioPlayer", "Foco de áudio negado pelo sistema")
        }

        cancelCrossfade()
        releasePlayer()

        val player = MediaPlayer()
        mediaPlayer = player

        try {
            configureMediaPlayerSource(player, track)

            player.setOnPreparedListener { mp ->
                if (mediaPlayer !== mp) {
                    releaseSinglePlayer(mp, detachEffects = true)
                    return@setOnPreparedListener
                }
                val actualDuration = mp.duration.toLong().coerceAtLeast(track.durationMs)
                val targetSeek = startPositionMs.toInt().coerceIn(0, mp.duration.coerceAtLeast(0))
                if (targetSeek > 0) {
                    runCatching { mp.seekTo(targetSeek) }
                }
                runCatching {
                    audioFxController.attachSession(mp.audioSessionId, isPrimary = true)
                }
                incomingFadeFactor = 1f
                outgoingFadeFactor = 0f
                mp.start()
                applyEffectiveVolume()

                _playerState.update {
                    it.copy(
                        currentTrack = track,
                        isPlaying = true,
                        durationMs = actualDuration,
                        positionMs = startPositionMs,
                        status = ResourceState.Ready(Unit),
                        statusBanner = null
                    )
                }
                startProgressLoop()
                onPlaybackServiceSignal(true, track)
                scope.launch { libraryRepository.recordPlayback(track) }
            }

            player.setOnCompletionListener { mp ->
                if (mediaPlayer === mp && !isCrossfading) {
                    onTrackCompleted()
                }
            }

            player.setOnErrorListener { mp, what, extra ->
                if (mediaPlayer === mp) {
                    logger.error("AudioPlayer", "Erro MediaPlayer what=$what extra=$extra para ${track.title}")
                    handleCorruptedTrack(track, "Falha ao decodificar faixa")
                }
                true
            }

            player.prepareAsync()
        } catch (t: Throwable) {
            logger.error("AudioPlayer", "Exceção ao carregar faixa ${track.title}", t)
            handleCorruptedTrack(track, "Arquivo inacessível ou removido")
        }
    }

    override fun togglePlayPause() {
        val state = _playerState.value
        val track = state.currentTrack ?: return
        if (state.isPlaying) {
            pause()
        } else {
            if (mediaPlayer == null) {
                playTrack(track, state.positionMs)
            } else {
                resume()
            }
        }
    }

    override fun pause() {
        screenResumeCoordinator.clearPendingResume()
        pendingScreenResumeJob?.cancel()
        cancelCrossfade()
        runCatching {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        }
        progressJob?.cancel()
        _playerState.update { it.copy(isPlaying = false) }
        onPlaybackServiceSignal(false, _playerState.value.currentTrack)
        persistNow()
    }

    override fun resume() {
        screenResumeCoordinator.clearPendingResume()
        pendingScreenResumeJob?.cancel()
        val track = _playerState.value.currentTrack ?: return
        val mp = mediaPlayer
        if (mp == null) {
            playTrack(track, _playerState.value.positionMs)
            return
        }
        if (requestAudioFocus()) {
            runCatching {
                incomingFadeFactor = 1f
                outgoingFadeFactor = 0f
                mp.start()
                applyEffectiveVolume()
                _playerState.update { it.copy(isPlaying = true, status = ResourceState.Ready(Unit)) }
                startProgressLoop()
                onPlaybackServiceSignal(true, track)
            }.onFailure { err ->
                logger.error("AudioPlayer", "Falha ao retomar reprodução", err)
                playTrack(track, _playerState.value.positionMs)
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        cancelCrossfade()
        val state = _playerState.value
        val clamped = positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(1L))
        runCatching {
            mediaPlayer?.seekTo(clamped.toInt())
        }
        _playerState.update { it.copy(positionMs = clamped) }
        persistNow()
    }

    override fun nextTrack() {
        val state = _playerState.value
        val target = resolveNextTrack(state, wrapAtEnd = true) ?: return
        playTrack(target, 0L)
    }

    override fun previousTrack() {
        val state = _playerState.value
        if (state.positionMs > 4000L) {
            seekTo(0L)
            return
        }
        val queue = state.queue
        if (queue.isEmpty()) return
        val target = resolvePreviousSequentialTrack(queue, state.currentTrack) ?: return
        playTrack(target, 0L)
    }

    override fun cycleRepeatMode() {
        val next = when (_playerState.value.repeatMode) {
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
            RepeatMode.OFF -> RepeatMode.ALL
        }
        _playerState.update { it.copy(repeatMode = next) }
        persistNow()
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _playerState.update { it.copy(volumeLevel = clamped, isMuted = clamped == 0f) }
        applyEffectiveVolume()
        persistNow()
    }

    override fun toggleMute() {
        _playerState.update { it.copy(isMuted = !it.isMuted) }
        applyEffectiveVolume()
        persistNow()
    }

    override fun clearErrorBanner() {
        _playerState.update { it.copy(statusBanner = null) }
    }

    override fun release() {
        persistNow()
        screenPowerMonitor.unregister()
        pendingScreenResumeJob?.cancel()
        settingsObserverJob?.cancel()
        progressJob?.cancel()
        cancelCrossfade()
        releasePlayer()
        audioFxController.releaseAll()
        abandonAudioFocus()
    }

    private fun resolveNextTrack(state: PlayerState, wrapAtEnd: Boolean): AudioTrack? =
        resolveNextSequentialTrack(state.queue, state.currentTrack, wrapAtEnd)

    private fun onTrackCompleted() {
        val state = _playerState.value
        when (state.repeatMode) {
            RepeatMode.ONE -> state.currentTrack?.let { playTrack(it, 0L) }
            RepeatMode.ALL -> {
                val target = resolveNextSequentialTrack(state.queue, state.currentTrack, wrapAtEnd = true)
                if (target != null) {
                    playTrack(target, 0L)
                } else {
                    _playerState.update { it.copy(isPlaying = false, positionMs = 0L) }
                    onPlaybackServiceSignal(false, state.currentTrack)
                }
            }
            RepeatMode.OFF -> {
                val next = resolveNextSequentialTrack(state.queue, state.currentTrack, wrapAtEnd = false)
                if (next != null) {
                    playTrack(next, 0L)
                } else {
                    _playerState.update { it.copy(isPlaying = false, positionMs = 0L) }
                    onPlaybackServiceSignal(false, state.currentTrack)
                }
            }
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (true) {
                val delayMs = if (isBackgroundMode) 1000L else 500L
                delay(delayMs)
                val state = _playerState.value
                val mp = mediaPlayer ?: break
                if (!state.isPlaying) break

                val newPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(state.positionMs)
                val liveDuration = runCatching { mp.duration.toLong() }.getOrDefault(state.durationMs)
                    .coerceAtLeast(state.durationMs)

                if (!isBackgroundMode) {
                    _playerState.update {
                        it.copy(
                            positionMs = newPos.coerceIn(0L, liveDuration.coerceAtLeast(1L)),
                            durationMs = liveDuration
                        )
                    }
                }

                maybeTriggerCrossfade(state.copy(positionMs = newPos, durationMs = liveDuration))

                val now = System.currentTimeMillis()
                if (now - lastPersistTick > 12_000L) {
                    lastPersistTick = now
                    persistNow(overridePositionMs = newPos)
                }
            }
        }
    }

    private fun maybeTriggerCrossfade(state: PlayerState) {
        val xfadeMs = crossfadeSeconds * 1000L
        if (xfadeMs <= 0L) return
        if (isCrossfading || preparingCrossfadePlayer != null || outgoingPlayer != null) return
        if (state.repeatMode == RepeatMode.ONE) return
        if (state.durationMs <= xfadeMs * 2L) return

        val remainingMs = state.durationMs - state.positionMs
        if (remainingMs in 300L..xfadeMs) {
            val wrap = state.repeatMode == RepeatMode.ALL
            val upcoming = resolveNextTrack(state, wrapAtEnd = wrap) ?: return

            if (upcoming.isCorrupted || upcoming.filePath == state.currentTrack?.filePath) return
            val actualFadeMs = remainingMs.coerceAtMost(xfadeMs)
            startCrossfadeTo(upcoming, actualFadeMs)
        }
    }

    private fun startCrossfadeTo(nextTrack: AudioTrack, fadeDurationMs: Long) {
        val oldPrimary = mediaPlayer ?: return
        val incoming = MediaPlayer()
        preparingCrossfadePlayer = incoming

        try {
            configureMediaPlayerSource(incoming, nextTrack)

            incoming.setOnPreparedListener { mp ->
                if (preparingCrossfadePlayer !== mp || !_playerState.value.isPlaying || mediaPlayer !== oldPrimary) {
                    releaseSinglePlayer(mp, detachEffects = true)
                    if (preparingCrossfadePlayer === mp) preparingCrossfadePlayer = null
                    return@setOnPreparedListener
                }

                preparingCrossfadePlayer = null
                isCrossfading = true

                outgoingPlayer = oldPrimary
                mediaPlayer = mp
                incomingFadeFactor = 0f
                outgoingFadeFactor = 1f

                runCatching {
                    audioFxController.attachSession(mp.audioSessionId, isPrimary = true)
                }
                applyEffectiveVolume()
                mp.start()

                val nextDuration = mp.duration.toLong().coerceAtLeast(nextTrack.durationMs)
                _playerState.update {
                    it.copy(
                        currentTrack = nextTrack,
                        isPlaying = true,
                        positionMs = 0L,
                        durationMs = nextDuration,
                        status = ResourceState.Ready(Unit),
                        statusBanner = null
                    )
                }
                onPlaybackServiceSignal(true, nextTrack)
                scope.launch { libraryRepository.recordPlayback(nextTrack) }

                crossfadeJob?.cancel()
                crossfadeJob = scope.launch {
                    val stepMs = 50L
                    val totalSteps = (fadeDurationMs / stepMs).toInt().coerceAtLeast(1)
                    for (step in 1..totalSteps) {
                        delay(stepMs)
                        if (!isCrossfading) break
                        val progress = (step.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
                        val angle = progress * (PI.toFloat() / 2f)
                        incomingFadeFactor = sin(angle)
                        outgoingFadeFactor = cos(angle)
                        applyEffectiveVolume()
                    }
                    finishCrossfade(oldPrimary, mp)
                }
            }

            incoming.setOnCompletionListener { mp ->
                if (mediaPlayer === mp && !isCrossfading) {
                    onTrackCompleted()
                }
            }

            incoming.setOnErrorListener { mp, what, extra ->
                logger.warn("AudioPlayer", "Crossfade falhou what=$what extra=$extra para ${nextTrack.title}")
                if (preparingCrossfadePlayer === mp) preparingCrossfadePlayer = null
                releaseSinglePlayer(mp, detachEffects = true)
                true
            }

            incoming.prepareAsync()
        } catch (t: Throwable) {
            logger.warn("AudioPlayer", "Falha ao preparar crossfade para ${nextTrack.title}: ${t.message}")
            preparingCrossfadePlayer = null
            releaseSinglePlayer(incoming, detachEffects = true)
        }
    }

    private fun finishCrossfade(oldPlayer: MediaPlayer, newPrimary: MediaPlayer) {
        if (outgoingPlayer === oldPlayer) {
            outgoingPlayer = null
        }
        releaseSinglePlayer(oldPlayer, detachEffects = true)
        isCrossfading = false
        incomingFadeFactor = 1f
        outgoingFadeFactor = 0f
        if (mediaPlayer === newPrimary) {
            runCatching { audioFxController.promoteToPrimary(newPrimary.audioSessionId) }
        }
        applyEffectiveVolume()
    }

    private fun cancelCrossfade() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        preparingCrossfadePlayer?.let { releaseSinglePlayer(it, detachEffects = true) }
        preparingCrossfadePlayer = null
        outgoingPlayer?.let { releaseSinglePlayer(it, detachEffects = true) }
        outgoingPlayer = null
        isCrossfading = false
        incomingFadeFactor = 1f
        outgoingFadeFactor = 0f
        applyEffectiveVolume()
    }

    private fun configureMediaPlayerSource(player: MediaPlayer, track: AudioTrack) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        player.setAudioAttributes(attrs)
        if (track.contentUri.startsWith("content://")) {
            player.setDataSource(context, Uri.parse(track.contentUri))
        } else {
            player.setDataSource(track.filePath)
        }
    }

    private fun handleCorruptedTrack(track: AudioTrack, reason: String) {
        cancelCrossfade()
        releasePlayer()
        _playerState.update {
            it.copy(
                isPlaying = false,
                status = ResourceState.Error("Falha ao reproduzir: ${track.title}"),
                statusBanner = "Arquivo indisponível ou corrompido: ${track.title}"
            )
        }
        onPlaybackServiceSignal(false, track)
        scope.launch { libraryRepository.markCorrupted(track.id, reason) }
    }

    private fun applyEffectiveVolume() {
        val state = _playerState.value
        val base = when {
            state.isMuted -> 0f
            isDucking -> (state.volumeLevel * 0.25f).coerceAtLeast(0f)
            else -> state.volumeLevel
        }
        val balance = (lastSyncedEq ?: audioFxController.getCurrentSettings()).audioBalance

        val (primaryLeft, primaryRight) = AudioEqMath.computeStereoVolumes(
            baseVolume = base * incomingFadeFactor,
            balance = balance
        )
        runCatching { mediaPlayer?.setVolume(primaryLeft, primaryRight) }

        outgoingPlayer?.let { out ->
            val (outLeft, outRight) = AudioEqMath.computeStereoVolumes(
                baseVolume = base * outgoingFadeFactor,
                balance = balance
            )
            runCatching { out.setVolume(outLeft, outRight) }
        }
    }

    private fun persistNow(overridePositionMs: Long? = null) {
        val state = _playerState.value
        val path = state.currentTrack?.filePath ?: return
        val posMs = overridePositionMs ?: state.positionMs
        val vol = state.volumeLevel
        val muted = state.isMuted
        val repeat = state.repeatMode
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) {
            settingsRepository.savePlaybackState(
                trackPath = path,
                positionMs = posMs,
                volume = vol,
                muted = muted,
                repeatMode = repeat
            )
        }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
    }

    private fun releaseSinglePlayer(mp: MediaPlayer, detachEffects: Boolean) {
        if (detachEffects) {
            runCatching { audioFxController.detachSession(mp.audioSessionId) }
        }
        runCatching {
            if (mp.isPlaying) mp.stop()
            mp.reset()
            mp.release()
        }
    }

    private fun releasePlayer() {
        progressJob?.cancel()
        mediaPlayer?.let { releaseSinglePlayer(it, detachEffects = true) }
        mediaPlayer = null
    }

    companion object {
        internal fun resolveNextSequentialTrack(
            queue: List<AudioTrack>,
            currentTrack: AudioTrack?,
            wrapAtEnd: Boolean
        ): AudioTrack? {
            if (queue.isEmpty()) return null
            val currentIdx = queue.indexOfFirst { it.filePath == currentTrack?.filePath }
            if (currentIdx < 0) {
                return queue.firstOrNull { !it.isCorrupted }
            }
            for (offset in 1..queue.size) {
                val rawIdx = currentIdx + offset
                if (rawIdx >= queue.size && !wrapAtEnd) return null
                val candidate = queue[rawIdx % queue.size]
                if (!candidate.isCorrupted) {
                    if (candidate.filePath == currentTrack?.filePath && queue.count { !it.isCorrupted } > 1) {
                        continue
                    }
                    return candidate
                }
            }
            return null
        }

        internal fun resolvePreviousSequentialTrack(
            queue: List<AudioTrack>,
            currentTrack: AudioTrack?
        ): AudioTrack? {
            if (queue.isEmpty()) return null
            val currentIdx = queue.indexOfFirst { it.filePath == currentTrack?.filePath }
            if (currentIdx < 0) {
                return queue.lastOrNull { !it.isCorrupted }
            }
            for (offset in 1..queue.size) {
                val idx = ((currentIdx - offset) % queue.size + queue.size) % queue.size
                val candidate = queue[idx]
                if (!candidate.isCorrupted) return candidate
            }
            return null
        }

        internal fun shouldAutoContinueOnCompletion(state: PlayerState): Boolean {
            if (state.repeatMode == RepeatMode.ONE || state.repeatMode == RepeatMode.ALL) return true
            return resolveNextSequentialTrack(state.queue, state.currentTrack, wrapAtEnd = false) != null
        }
    }
}

package dev.sifi11.materialisland.island

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*

/**
 * In-process hub between the event sources (notification listener, broadcast receivers, the
 * settings screen's preview buttons) and the overlay that draws the island.
 */
object IslandBus {
    val events = MutableSharedFlow<IslandEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _media = MutableStateFlow<MediaInfo?>(null)
    val media: StateFlow<MediaInfo?> = _media.asStateFlow()
    private val _progress = MutableStateFlow<LiveProgress?>(null)
    /** The running download (or other progress) the island tracks, set by the notification listener. */
    val progress: StateFlow<LiveProgress?> = _progress.asStateFlow()

    /** Set while the overlay is attached, so the app can tell whether previews will show. */
    @Volatile var overlayRunning = false

    /** Installed by the media tracker while the notification listener is connected. */
    @Volatile var mediaCommandHandler: ((MediaCommand) -> Unit)? = null

    fun post(event: IslandEvent) { events.tryEmit(event) }
    fun updateMedia(info: MediaInfo?) { _media.value = info }
    fun updateProgress(info: LiveProgress?) { _progress.value = info }
    fun sendMediaCommand(command: MediaCommand) { mediaCommandHandler?.invoke(command) }
}

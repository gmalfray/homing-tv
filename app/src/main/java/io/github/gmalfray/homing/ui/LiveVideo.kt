package io.github.gmalfray.homing.ui

import android.net.Uri
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import io.github.gmalfray.homing.data.ErrorReport
import io.github.gmalfray.homing.data.freebox.FreeboxStream
import io.github.gmalfray.homing.data.media.musicPlaying
import kotlinx.coroutines.delay

/**
 * Direct d'une chaîne de la Freebox, sans commandes. La vidéo est posée derrière la fenêtre : l'appelant garde une
 * image devant elle jusqu'à [onVisible] (vrai à la première image, faux quand elle s'arrête). Une chaîne n'a pas de
 * fin : [onFinished] est appelé au bout de [maxMs] (null : jamais), si le flux est perdu, ou si une autre app prend le son.
 * La connexion à la Freebox n'existe que tant que l'écran est au premier plan.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun LiveVideo(url: String, muted: Boolean, maxMs: Long?, onVisible: (Boolean) -> Unit, onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val currentOnVisible by rememberUpdatedState(onVisible)
    val currentOnFinished by rememberUpdatedState(onFinished)
    var player by remember { mutableStateOf<ExoPlayer?>(null) }

    LifecycleResumeEffect(url) {
        // Retour de Spotify, par exemple : l'aperçu s'efface au lieu de couper la musique.
        if (musicPlaying(context)) {
            currentOnFinished()
        } else {
            player = livePlayer(context, url).apply {
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() = currentOnVisible(true)
                    override fun onPlayerError(error: PlaybackException) {
                        ErrorReport.note("Direct Freebox", error)
                        currentOnFinished()
                    }
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady) currentOnFinished()
                    }
                })
            }
        }
        onPauseOrDispose {
            currentOnVisible(false)
            player?.release()
            player = null
        }
    }
    LaunchedEffect(player, muted) {
        player?.run {
            volume = if (muted) 0f else 1f
            // Le son n'est demandé à Android qu'une fois allumé : muet, l'aperçu ne coupe personne.
            setAudioAttributes(MOVIE_SOUND, !muted)
        }
    }
    LaunchedEffect(url, maxMs) {
        if (maxMs != null) { delay(maxMs); currentOnFinished() }
    }
    AndroidView(
        factory = {
            SurfaceView(it).apply {
                // Android ne crée la surface qu'au dessin suivant de la fenêtre : on le demande, l'écran peut être immobile.
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> view.post { view.invalidate() } }
            }
        },
        modifier = modifier,
        update = { view -> player?.setVideoSurfaceView(view) },
    )
}

@OptIn(UnstableApi::class)
private fun livePlayer(context: android.content.Context, url: String): ExoPlayer {
    val source = ProgressiveMediaSource.Factory(
        { FreeboxDataSource() },
        ExtractorsFactory {
            arrayOf(
                TsExtractor(
                    TsExtractor.MODE_SINGLE_PMT,
                    TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
                    SubtitleParser.Factory.UNSUPPORTED,
                    TimestampAdjuster(0),
                    // En HD, les chaînes n'envoient que des points d'accès, jamais d'image IDR.
                    DefaultTsPayloadReaderFactory(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES),
                    TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES,
                ),
            )
        },
    ).setLoadErrorHandlingPolicy(ReopenStream).createMediaSource(MediaItem.fromUri(url))
    return ExoPlayer.Builder(context)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 10_000, LIVE_RESERVE_MS, LIVE_RESERVE_MS).build())
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage("fr")
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            volume = 0f
            setMediaSource(source)
            prepare()
            play()
        }
}

/** Vidéo d'avance au départ et après un manque : elle n'augmente plus ensuite, le direct arrivant à la vitesse où il se lit. */
private const val LIVE_RESERVE_MS = 1_200

/** Un paquet perdu peut rendre le flux illisible : on rouvre la chaîne, l'image restant en place, au lieu de renoncer. */
@OptIn(UnstableApi::class)
private object ReopenStream : DefaultLoadErrorHandlingPolicy(3) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = 200L
}

private val MOVIE_SOUND = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

/** [FreeboxStream] vu par le lecteur : des octets sans fin connue. */
@OptIn(UnstableApi::class)
private class FreeboxDataSource : BaseDataSource(/* isNetwork = */ true) {
    private var stream: FreeboxStream? = null
    private var uri: Uri? = null
    private var started = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        FreeboxStream(dataSpec.uri.toString()).also { stream = it }.open()
        started = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = stream?.read(buffer, offset, length) ?: return C.RESULT_END_OF_INPUT
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        stream?.run {
            close()
            Log.i("FreeboxLive", "flux fermé : $received paquets reçus, $lost perdus")
        }
        stream = null
        if (started) { started = false; transferEnded() }
    }
}

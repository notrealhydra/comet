package com.music.comet.recognition

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Foreground-only short clip recorder that stores clips in an isolated cache directory
 * and guarantees deletion after matching or cancellation.
 */
class AudioClipRecorder(private val cacheDir: File) {
    private val clipDir: File = File(cacheDir, "recognition_clips").apply { mkdirs() }
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    constructor(context: Context) : this(context.cacheDir)

    /** Removes any leftover temp clips from an interrupted session. */
    fun purgeStaleClips() {
        runCatching {
            clipDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun start(context: Context): Result<File> {
        stopAndDelete()
        purgeStaleClips()
        val outFile = File(clipDir, "clip_${UUID.randomUUID()}.m4a")
        return runCatching {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(64_000)
            rec.setAudioSamplingRate(22_050)
            rec.setAudioChannels(1)
            rec.setMaxDuration(MAX_CLIP_DURATION_MS)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            currentFile = outFile
            outFile
        }.onFailure {
            safeDelete(outFile)
            releaseRecorderOnly()
        }
    }

    fun stopForMatching(): File? {
        val file = currentFile
        val rec = recorder
        recorder = null
        currentFile = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        return file?.takeIf { it.exists() && it.length() > 0L } ?: run {
            safeDelete(file)
            null
        }
    }

    fun stopAndDelete() {
        val file = currentFile
        releaseRecorderOnly()
        currentFile = null
        safeDelete(file)
    }

    private fun releaseRecorderOnly() {
        val rec = recorder ?: return
        recorder = null
        runCatching { rec.stop() }
        runCatching { rec.reset() }
        runCatching { rec.release() }
    }

    companion object {
        const val MAX_CLIP_DURATION_MS = 10_000

        fun safeDelete(file: File?) {
            if (file == null) return
            runCatching { if (file.exists()) file.delete() }
        }
    }
}

/**
 * Runs recognition on [clipFile] and unconditionally deletes [clipFile] afterward,
 * whether recognition succeeds, returns no match, fails, or is cancelled.
 */
suspend fun recogniseAndDeleteClip(
    provider: SongRecognitionProvider,
    clipFile: File,
    mimeType: String = "audio/mp4",
    historyStore: RecognitionHistorySink? = null,
): RecognitionResult {
    return try {
        val result = withContext(Dispatchers.IO) {
            provider.recognise(clipFile, mimeType)
        }
        if (result is RecognitionResult.Match) {
            historyStore?.add(result.track)
        }
        result
    } catch (e: CancellationException) {
        throw e
    } finally {
        AudioClipRecorder.safeDelete(clipFile)
    }
}

interface RecognitionHistorySink {
    fun add(track: RecognizedTrack)
}

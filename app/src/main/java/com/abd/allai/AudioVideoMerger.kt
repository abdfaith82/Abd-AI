package com.abd.allai
// Reused from «محرك التحريك» (anim-engine v1.6), same author; package renamed only.

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Merges an audio file (mp3/m4a/wav/ogg…) into the rendered silent MP4.
 * Video samples are copied untouched; audio is decoded and re-encoded
 * to AAC, written interleaved by presentation timestamp.
 */
object AudioVideoMerger {

    fun merge(context: Context, silentVideo: File, audioUri: Uri, outFile: File) =
        mergeInternal(context, silentVideo, audioUri, null, outFile)

    fun mergeFile(context: Context, silentVideo: File, audioFile: File, outFile: File) =
        mergeInternal(context, silentVideo, null, audioFile, outFile)

    private fun mergeInternal(
        context: Context, silentVideo: File,
        audioUri: Uri?, audioFile: File?, outFile: File
    ) {
        // --- video track (copy) ---
        val videoExtractor = MediaExtractor().apply {
            setDataSource(silentVideo.absolutePath)
        }
        var videoTrack = -1
        var videoFormat: MediaFormat? = null
        for (i in 0 until videoExtractor.trackCount) {
            val f = videoExtractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                videoTrack = i; videoFormat = f; break
            }
        }
        check(videoTrack >= 0 && videoFormat != null) { "no video track" }
        videoExtractor.selectTrack(videoTrack)
        val videoDurationUs = videoFormat.getLong(MediaFormat.KEY_DURATION)

        // --- audio decode setup ---
        val audioExtractor = MediaExtractor()
        if (audioFile != null) {
            audioExtractor.setDataSource(audioFile.absolutePath)
        } else {
            context.contentResolver.openFileDescriptor(audioUri!!, "r")?.use { pfd ->
                audioExtractor.setDataSource(pfd.fileDescriptor)
            } ?: error("تعذر فتح ملف الصوت")
        }
        var audioTrack = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until audioExtractor.trackCount) {
            val f = audioExtractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                audioTrack = i; audioFormat = f; break
            }
        }
        check(audioTrack >= 0 && audioFormat != null) { "لا يوجد مسار صوتي في الملف" }
        audioExtractor.selectTrack(audioTrack)

        val decoder = MediaCodec.createDecoderByType(
            audioFormat.getString(MediaFormat.KEY_MIME)!!
        )
        decoder.configure(audioFormat, null, null, 0)
        decoder.start()

        val sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val aacFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath,
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val outVideoTrack = muxer.addTrack(videoFormat)
        var outAudioTrack = -1
        var muxerStarted = false

        // Pending encoded audio samples waiting for muxer start / interleave
        data class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)
        val pendingAudio = ArrayDeque<Sample>()

        fun writeAudio(sample: Sample) {
            val info = MediaCodec.BufferInfo().apply {
                set(0, sample.data.size, sample.ptsUs, sample.flags)
            }
            muxer.writeSampleData(outAudioTrack,
                ByteBuffer.wrap(sample.data), info)
        }

        val videoBuffer = ByteBuffer.allocate(2 * 1024 * 1024)
        var videoDone = false
        var nextVideoPts = 0L
        var audioInputDone = false
        var audioDecodeDone = false
        var audioEncodeDone = false
        val info = MediaCodec.BufferInfo()

        fun readNextVideo(): Boolean {
            videoBuffer.clear()
            val size = videoExtractor.readSampleData(videoBuffer, 0)
            if (size < 0) return false
            nextVideoPts = videoExtractor.sampleTime
            val flags = if (videoExtractor.sampleFlags and
                MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            val vInfo = MediaCodec.BufferInfo().apply {
                set(0, size, nextVideoPts, flags)
            }
            muxer.writeSampleData(outVideoTrack, videoBuffer, vInfo)
            videoExtractor.advance()
            return true
        }

        while (!videoDone || !audioEncodeDone) {
            // Feed decoder
            if (!audioInputDone) {
                val idx = decoder.dequeueInputBuffer(0)
                if (idx >= 0) {
                    val buf = decoder.getInputBuffer(idx)!!
                    val size = audioExtractor.readSampleData(buf, 0)
                    if (size < 0 || audioExtractor.sampleTime > videoDurationUs) {
                        decoder.queueInputBuffer(idx, 0, 0, 0,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        audioInputDone = true
                    } else {
                        decoder.queueInputBuffer(idx, 0, size,
                            audioExtractor.sampleTime, 0)
                        audioExtractor.advance()
                    }
                }
            }
            // Decoder -> encoder
            if (!audioDecodeDone) {
                val idx = decoder.dequeueOutputBuffer(info, 0)
                if (idx >= 0) {
                    val pcm = decoder.getOutputBuffer(idx)
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (pcm != null && info.size > 0) {
                        var offset = info.offset
                        var remaining = info.size
                        while (remaining > 0) {
                            val eIdx = encoder.dequeueInputBuffer(10_000)
                            if (eIdx < 0) break
                            val eBuf = encoder.getInputBuffer(eIdx)!!
                            val chunk = minOf(remaining, eBuf.capacity())
                            pcm.position(offset)
                            pcm.limit(offset + chunk)
                            eBuf.clear()
                            eBuf.put(pcm)
                            encoder.queueInputBuffer(eIdx, 0, chunk,
                                info.presentationTimeUs, 0)
                            offset += chunk
                            remaining -= chunk
                        }
                    }
                    decoder.releaseOutputBuffer(idx, false)
                    if (eos) {
                        val eIdx = encoder.dequeueInputBuffer(10_000)
                        if (eIdx >= 0) encoder.queueInputBuffer(eIdx, 0, 0, 0,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        audioDecodeDone = true
                    }
                }
            }
            // Encoder output
            if (!audioEncodeDone) {
                val idx = encoder.dequeueOutputBuffer(info, 0)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outAudioTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                        while (pendingAudio.isNotEmpty()) {
                            writeAudio(pendingAudio.removeFirst())
                        }
                    }
                    idx >= 0 -> {
                        val buf = encoder.getOutputBuffer(idx)
                        if (buf != null && info.size > 0 &&
                            info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val data = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.get(data)
                            val sample = Sample(data, info.presentationTimeUs,
                                info.flags)
                            if (muxerStarted) writeAudio(sample)
                            else pendingAudio.add(sample)
                        }
                        val eos = info.flags and
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        encoder.releaseOutputBuffer(idx, false)
                        if (eos) audioEncodeDone = true
                    }
                }
            }
            // Interleave video once muxer is running
            if (muxerStarted && !videoDone) {
                if (!readNextVideo()) videoDone = true
            }
            if (!muxerStarted && audioEncodeDone && !videoDone) {
                // Audio produced no format (should not happen): start anyway
                muxer.start()
                muxerStarted = true
            }
        }

        if (muxerStarted) muxer.stop()
        muxer.release()
        decoder.stop(); decoder.release()
        encoder.stop(); encoder.release()
        videoExtractor.release()
        audioExtractor.release()
    }
}

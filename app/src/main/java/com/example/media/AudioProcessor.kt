package com.example.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.example.model.AiException
import com.example.model.AudioCut
import com.example.model.ProjectData
import com.example.model.speechWeights
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

object AudioProcessor {

    fun wrapPcmAsWav(
        pcmBytes: ByteArray,
        sampleRate: Int = 24000,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val dataLen = pcmBytes.size
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val out = ByteArray(44 + dataLen)

        fun writeAscii(offset: Int, s: String) {
            for (i in s.indices) out[offset + i] = s[i].code.toByte()
        }
        fun writeIntLE(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((v ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun writeShortLE(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        }

        writeAscii(0, "RIFF")
        writeIntLE(4, 36 + dataLen)
        writeAscii(8, "WAVE")
        writeAscii(12, "fmt ")
        writeIntLE(16, 16)
        writeShortLE(20, 1) // PCM
        writeShortLE(22, channels)
        writeIntLE(24, sampleRate)
        writeIntLE(28, byteRate)
        writeShortLE(32, blockAlign)
        writeShortLE(34, bitsPerSample)
        writeAscii(36, "data")
        writeIntLE(40, dataLen)
        System.arraycopy(pcmBytes, 0, out, 44, dataLen)
        return out
    }

    /**
     * Trims excessive leading/trailing silence and normalizes active speech RMS loudness
     * so every scene narration has uniform volume and crisp timing.
     */
    fun normalizeTtsPcm(
        pcmBytes: ByteArray,
        sampleRate: Int = 24000,
        channels: Int = 1
    ): ByteArray {
        val bytesPerFrame = max(1, channels) * 2
        val totalFrames = pcmBytes.size / bytesPerFrame
        if (totalFrames < sampleRate / 10) return pcmBytes

        val samples = ShortArray(totalFrames * channels)
        for (i in samples.indices) {
            val base = i * 2
            samples[i] = ((pcmBytes[base].toInt() and 0xFF) or (pcmBytes[base + 1].toInt() shl 8)).toShort()
        }

        val framePeak = IntArray(totalFrames)
        for (f in 0 until totalFrames) {
            var p = 0
            for (c in 0 until channels) {
                val v = abs(samples[f * channels + c].toInt())
                if (v > p) p = v
            }
            framePeak[f] = p
        }

        // Trim silence below ~ -42 dBFS (260 / 32768), keeping crisp padding
        val trimThresh = 260
        var firstActive = 0
        while (firstActive < totalFrames && framePeak[firstActive] < trimThresh) firstActive++
        var lastActive = totalFrames - 1
        while (lastActive > firstActive && framePeak[lastActive] < trimThresh) lastActive--

        if (firstActive >= lastActive) return pcmBytes

        val padStart = (sampleRate * 0.05).toInt()
        val padEnd = (sampleRate * 0.08).toInt()
        val startF = max(0, firstActive - padStart)
        val endF = min(totalFrames - 1, lastActive + padEnd)
        val outFrames = endF - startF + 1

        // Compute RMS over active speech frames (> -36 dBFS ~ 520)
        var sumSq = 0.0
        var activeSamples = 0L
        var maxPeak = 1
        for (f in startF..endF) {
            if (framePeak[f] > maxPeak) maxPeak = framePeak[f]
            if (framePeak[f] >= 520) {
                for (c in 0 until channels) {
                    val s = samples[f * channels + c].toDouble() / 32768.0
                    sumSq += s * s
                    activeSamples++
                }
            }
        }
        val activeRms = if (activeSamples > 0) sqrt(sumSq / activeSamples) else 0.0
        val targetRms = 0.16 // ~ -16 dBFS uniform narration loudness
        var gain = if (activeRms > 1e-4) (targetRms / activeRms) else 1.0
        gain = gain.coerceIn(0.4, 4.0)
        val maxGainForPeak = 29500.0 / maxPeak
        if (gain > maxGainForPeak) gain = maxGainForPeak

        val out = ByteArray(outFrames * bytesPerFrame)
        for (f in 0 until outFrames) {
            val srcF = startF + f
            for (c in 0 until channels) {
                val scaled = (samples[srcF * channels + c] * gain).toInt().coerceIn(-32768, 32767)
                val dstIdx = (f * channels + c) * 2
                out[dstIdx] = (scaled and 0xFF).toByte()
                out[dstIdx + 1] = ((scaled ushr 8) and 0xFF).toByte()
            }
        }
        return out
    }

    private data class WavInfo(
        val audioFormat: Int,
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val dataOffset: Int,
        val dataSize: Int
    )

    private fun parseWavHeader(bytes: ByteArray): WavInfo? {
        if (bytes.size < 44) return null
        fun ascii(off: Int, len: Int) = String(bytes, off, len, Charsets.US_ASCII)
        if (ascii(0, 4) != "RIFF" || ascii(8, 4) != "WAVE") return null

        fun u16(off: Int): Int = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        fun u32(off: Int): Int =
            (bytes[off].toInt() and 0xFF) or
                ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                ((bytes[off + 2].toInt() and 0xFF) shl 16) or
                ((bytes[off + 3].toInt() and 0xFF) shl 24)

        var pos = 12
        var fmtFound = false
        var audioFormat = 1
        var channels = 1
        var sampleRate = 24000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val id = ascii(pos, 4)
            val size = u32(pos + 4).coerceAtLeast(0)
            val bodyStart = pos + 8
            if (id == "fmt " && bodyStart + 16 <= bytes.size) {
                audioFormat = u16(bodyStart)
                channels = u16(bodyStart + 2)
                sampleRate = u32(bodyStart + 4)
                bitsPerSample = u16(bodyStart + 14)
                fmtFound = true
            } else if (id == "data") {
                dataOffset = bodyStart
                dataSize = min(size, bytes.size - bodyStart).coerceAtLeast(0)
                break
            }
            val next = bodyStart + size + (size and 1)
            if (next <= pos) break
            pos = next
        }
        if (!fmtFound || dataOffset < 0 || channels <= 0 || sampleRate <= 0) return null
        return WavInfo(audioFormat, channels, sampleRate, bitsPerSample, dataOffset, dataSize)
    }

    fun mediaDuration(file: File): Double {
        if (!file.exists()) return 0.0
        if (file.extension.equals("wav", ignoreCase = true) && file.length() in 44L..(64L * 1024L * 1024L)) {
            try {
                val info = parseWavHeader(file.readBytes())
                if (info != null && info.audioFormat == 1 && info.bitsPerSample > 0) {
                    val bytesPerSec = info.sampleRate.toDouble() * info.channels * (info.bitsPerSample / 8.0)
                    if (bytesPerSec > 0.0) return info.dataSize / bytesPerSec
                }
            } catch (_: Exception) {
            }
        }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()
            if (durMs != null && durMs > 0) {
                durMs / 1000.0
            } else {
                extractorDuration(file)
            }
        } catch (_: Exception) {
            extractorDuration(file)
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun extractorDuration(file: File): Double {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/") && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    return fmt.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0
                }
            }
            0.0
        } catch (_: Exception) {
            0.0
        } finally {
            extractor.release()
        }
    }

    /**
     * Detects silences < -32 dB lasting >= 0.28s, matching FFmpeg silencedetect=noise=-32dB:d=0.28.
     */
    fun detectSilences(file: File): List<Pair<Double, Double>> {
        val decoded = decodeAllToMonoPcm(file) ?: return emptyList()
        val samples = decoded.first
        val sampleRate = decoded.second
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()

        val winSamples = max(1, (sampleRate * 0.02).toInt()) // 20ms windows
        val thresholdDb = -32.0
        val minSilDur = 0.28
        val silences = mutableListOf<Pair<Double, Double>>()

        var inSilence = false
        var silStartSec = 0.0
        var idx = 0
        while (idx < samples.size) {
            val end = min(samples.size, idx + winSamples)
            var sumSq = 0.0
            for (j in idx until end) {
                val s = samples[j].toDouble() / 32768.0
                sumSq += s * s
            }
            val rms = sqrt(sumSq / max(1, end - idx))
            val db = if (rms > 1e-9) 20.0 * log10(rms) else -120.0
            val tSec = idx.toDouble() / sampleRate

            if (db < thresholdDb) {
                if (!inSilence) {
                    inSilence = true
                    silStartSec = tSec
                }
            } else {
                if (inSilence) {
                    val len = tSec - silStartSec
                    if (len >= minSilDur && len > 0.2) {
                        silences.add(((silStartSec + tSec) / 2.0) to len)
                    }
                    inSilence = false
                }
            }
            idx = end
        }
        if (inSilence) {
            val endSec = samples.size.toDouble() / sampleRate
            val len = endSec - silStartSec
            if (len >= minSilDur && len > 0.2) {
                silences.add(((silStartSec + endSec) / 2.0) to len)
            }
        }
        return silences
    }

    fun splitFullAudio(project: ProjectData, fullAudioFile: File): ProjectData {
        val plan = project.plan ?: throw AiException("Rancangan belum dibuat.")
        val dur = mediaDuration(fullAudioFile)
        if (dur <= 0.0) {
            throw AiException("File audio tidak terbaca.")
        }
        val scenes = plan.scenes
        val weights = scenes.map { max(1, speechWeights(it.narration).second.sum()) }
        val tot = weights.sum().toDouble()
        val silences = detectSilences(fullAudioFile)

        val bounds = mutableListOf(0.0)
        var acc = 0
        var prev = 0.0
        for (k in 0 until scenes.size - 1) {
            acc += weights[k]
            val target = dur * acc / tot
            val win = max(1.5, 0.35 * dur * weights[k] / tot)
            var best = target
            var score = 1e9
            for ((mid, len) in silences) {
                val dist = abs(mid - target)
                if (dist <= win) {
                    val sc = dist / win - 0.5 * min(len, 1.0)
                    if (sc < score) {
                        best = mid
                        score = sc
                    }
                }
            }
            best = max(best, prev + 1.2)
            best = min(best, dur - 1.2 * (scenes.size - 1 - k))
            bounds.add(best)
            prev = best
        }
        bounds.add(dur)

        val updatedScenes = scenes.mapIndexed { i, sc ->
            val st = round(bounds[i] * 100.0) / 100.0
            val dd = round((bounds[i + 1] - bounds[i]) * 100.0) / 100.0
            sc.copy(acut = AudioCut(st, dd))
        }
        return project.copy(plan = plan.copy(scenes = updatedScenes))
    }

    /**
     * Decodes a segment [startSec, startSec + takeSec] from [file] and resamples it to stereo 44100 Hz PCM16.
     */
    fun decodeSegmentToStereo44k(
        file: File,
        startSec: Double,
        takeSec: Double,
        targetRate: Int = 44100
    ): ShortArray {
        if (file.extension.equals("wav", ignoreCase = true) && file.length() in 44L..(64L * 1024L * 1024L)) {
            try {
                val bytes = file.readBytes()
                val info = parseWavHeader(bytes)
                if (info != null && info.audioFormat == 1 && info.bitsPerSample == 16) {
                    val bytesPerFrame = info.channels * 2
                    val totalFrames = info.dataSize / bytesPerFrame
                    if (totalFrames > 0) {
                        val startFrame = (startSec * info.sampleRate).toInt().coerceIn(0, totalFrames)
                        val takeFrames = (takeSec * info.sampleRate).toInt().coerceAtLeast(1)
                        val endFrame = min(totalFrames, startFrame + takeFrames)
                        val srcFrames = (endFrame - startFrame).coerceAtLeast(0)
                        if (srcFrames == 0) return ShortArray(0)

                        val leftList = ShortArray(srcFrames)
                        val rightList = ShortArray(srcFrames)
                        for (f in 0 until srcFrames) {
                            val base = info.dataOffset + (startFrame + f) * bytesPerFrame
                            val l = ((bytes[base].toInt() and 0xFF) or (bytes[base + 1].toInt() shl 8)).toShort()
                            val r = if (info.channels == 1) {
                                l
                            } else {
                                ((bytes[base + 2].toInt() and 0xFF) or (bytes[base + 3].toInt() shl 8)).toShort()
                            }
                            leftList[f] = l
                            rightList[f] = r
                        }
                        if (info.sampleRate == targetRate) {
                            val out = ShortArray(srcFrames * 2)
                            for (i in 0 until srcFrames) {
                                out[i * 2] = leftList[i]
                                out[i * 2 + 1] = rightList[i]
                            }
                            return out
                        }
                        val ratio = info.sampleRate.toDouble() / targetRate.toDouble()
                        val outFrames = (srcFrames / ratio).toInt().coerceAtLeast(1)
                        val out = ShortArray(outFrames * 2)
                        for (i in 0 until outFrames) {
                            val srcPos = i * ratio
                            val i0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
                            val i1 = (i0 + 1).coerceIn(0, srcFrames - 1)
                            val frac = srcPos - i0
                            out[i * 2] = (leftList[i0] * (1.0 - frac) + leftList[i1] * frac).toInt()
                                .coerceIn(-32768, 32767).toShort()
                            out[i * 2 + 1] = (rightList[i0] * (1.0 - frac) + rightList[i1] * frac).toInt()
                                .coerceIn(-32768, 32767).toShort()
                        }
                        return out
                    }
                }
            } catch (_: Exception) {
            }
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return ShortArray(0)
            extractor.selectTrack(audioTrack)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val startUs = (startSec * 1_000_000.0).toLong().coerceAtLeast(0L)
            val endUs = ((startSec + takeSec) * 1_000_000.0).toLong()
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val leftList = ArrayList<Short>(max(1024, (takeSec * srcRate).toInt()))
            val rightList = ArrayList<Short>(max(1024, (takeSec * srcRate).toInt()))

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val timeoutUs = 10_000L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val ptsUs = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                            if (ptsUs > endUs + 500_000L) {
                                // Close enough past end window
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, timeoutUs)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val count = shortBuf.remaining()
                        val frameCount = count / max(1, srcChannels)
                        val frameDurUs = 1_000_000.0 / max(1, srcRate)

                        for (f in 0 until frameCount) {
                            val pts = info.presentationTimeUs + (f * frameDurUs).toLong()
                            val l: Short
                            val r: Short
                            if (srcChannels == 1) {
                                val v = shortBuf.get()
                                l = v
                                r = v
                            } else {
                                l = shortBuf.get()
                                r = shortBuf.get()
                                for (c in 2 until srcChannels) shortBuf.get()
                            }
                            if (pts in startUs..endUs) {
                                leftList.add(l)
                                rightList.add(r)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs > endUs) {
                        outputDone = true
                    }
                }
            }

            if (leftList.isEmpty()) return ShortArray(0)
            if (srcRate == targetRate) {
                val out = ShortArray(leftList.size * 2)
                for (i in leftList.indices) {
                    out[i * 2] = leftList[i]
                    out[i * 2 + 1] = rightList[i]
                }
                return out
            }

            val ratio = srcRate.toDouble() / targetRate.toDouble()
            val outFrames = ((leftList.size / ratio)).toInt().coerceAtLeast(1)
            val out = ShortArray(outFrames * 2)
            for (i in 0 until outFrames) {
                val srcPos = i * ratio
                val i0 = srcPos.toInt().coerceIn(0, leftList.size - 1)
                val i1 = (i0 + 1).coerceIn(0, leftList.size - 1)
                val frac = srcPos - i0
                val l = (leftList[i0] * (1.0 - frac) + leftList[i1] * frac).toInt().coerceIn(-32768, 32767).toShort()
                val r = (rightList[i0] * (1.0 - frac) + rightList[i1] * frac).toInt().coerceIn(-32768, 32767).toShort()
                out[i * 2] = l
                out[i * 2 + 1] = r
            }
            return out
        } catch (_: Exception) {
            return ShortArray(0)
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    private fun decodeAllToMonoPcm(file: File): Pair<ShortArray, Int>? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val mono = ArrayList<Short>(sampleRate * 10)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val timeoutUs = 10_000L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, timeoutUs)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val ch = max(1, channels)
                        val frames = shortBuf.remaining() / ch
                        for (f in 0 until frames) {
                            var sum = 0
                            for (c in 0 until ch) sum += shortBuf.get().toInt()
                            mono.add((sum / ch).toShort())
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                }
            }
            return mono.toShortArray() to sampleRate
        } catch (_: Exception) {
            return null
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }
}

package com.example.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import com.example.data.StudioRepository
import com.example.media.AudioProcessor
import com.example.model.AppSettings
import com.example.model.JobStatus
import com.example.model.ProjectData
import com.example.model.ScenePlan
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.ThemeDef
import com.example.model.hexToColorInt
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class VideoEncoder(
    private val context: Context,
    private val repo: StudioRepository
) {
    private data class SceneTiming(
        val d: Double,
        val lead: Double,
        val tail: Double,
        val src: Triple<File, Double, Double>?,
        val vo: Double
    )

    fun renderProject(
        pid: String,
        onProgress: (JobStatus) -> Unit
    ) {
        onProgress(JobStatus(state = "running", progress = 0, message = "Menyiapkan…"))
        val settings: AppSettings = repo.loadSettings()
        val project: ProjectData = repo.loadProject(pid) ?: throw IllegalStateException("Proyek tidak ditemukan.")
        val plan: StoryPlan = project.plan ?: throw IllegalStateException("Rancangan belum dibuat.")
        val scenes = plan.scenes
        val n = scenes.size
        val quality = StudioConstants.QUALITY[settings.quality] ?: StudioConstants.QUALITY["normal"]!!
        val w = quality.width
        val h = quality.height
        val fps = quality.fps
        val theme = StudioConstants.THEMES[plan.theme] ?: StudioConstants.THEMES["dongeng"]!!
        val mediaDir = repo.mediaDir(pid)
        val imgDir = repo.imgDir(pid)
        val workDir = File(repo.projectDir(pid), "work").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val introOn = settings.intro
        val outroOn = settings.outro

        val tim = scenes.mapIndexed { i, sc ->
            val lead = if (i == 0 && introOn) 2.0 else 0.0
            val tail = if (i == n - 1 && outroOn) 2.2 else 0.0
            val ap = sc.audio?.let { File(mediaDir, it) }?.takeIf { it.exists() }
            val cut = sc.acut
            val fullFile = project.fullAudio?.let { File(mediaDir, it) }?.takeIf { it.exists() }

            if (ap != null) {
                val ad = AudioProcessor.mediaDuration(ap)
                val base = max(1.5, ad + 0.35)
                SceneTiming(base + lead + tail, lead, tail, Triple(ap, 0.0, ad + 0.2), ad)
            } else if (cut != null && fullFile != null) {
                val base = max(1.5, cut.dur)
                SceneTiming(base + lead + tail, lead, tail, Triple(fullFile, cut.start, base), base - 0.25)
            } else {
                val base = max(1.5, sc.duration)
                SceneTiming(base + lead + tail, lead, tail, null, base - 0.4)
            }
        }

        val total = tim.sumOf { it.d }
        val trans = (0 until n - 1).map { i ->
            val dMin = min(tim[i].d, tim[i + 1].d)
            (min(StudioConstants.STYLE_TRANS_MAX, 0.25 * dMin) * 1000.0).roundToInt() / 1000.0
        }

        val sceneStarts = DoubleArray(n)
        var acc = 0.0
        for (i in 0 until n) {
            sceneStarts[i] = acc
            acc += tim[i].d
        }

        val renderer = MotionRenderer(
            context = context,
            dataDir = repo.dataDir,
            theme = theme,
            width = w,
            height = h,
            fps = fps,
            brand = settings.brand,
            layout = settings.layout,
            nScenes = n,
            title = plan.title,
            genre = plan.genre,
            outro = (settings.outroTitle.ifBlank { "TAMAT" }) to settings.outroSub
        )

        val videoOnlyFile = File(workDir, "video_only.mp4")
        val audioOnlyFile = File(workDir, "audio_only.m4a")
        val outFile = repo.videoFile(pid)

        try {
            // 1. Prepare scenes
            val prepared = ArrayList<MotionRenderer.PreparedScene>(n)
            for (i in 0 until n) {
                val sc = scenes[i]
                val ip = sc.image?.let { File(imgDir, it) }?.takeIf { it.exists() }
                val rawImg = if (ip != null) {
                    BitmapFactory.decodeFile(ip.absolutePath) ?: placeholderImage(sc, theme)
                } else {
                    placeholderImage(sc, theme)
                }
                val clipLen = tim[i].d + (if (i < n - 1) trans[i] else 0.0)
                val p = renderer.prepare(
                    sc = sc,
                    si = i,
                    d = tim[i].d,
                    clipLen = clipLen,
                    rawImg = rawImg,
                    vo0 = 0.12,
                    vo1 = tim[i].vo,
                    lead = tim[i].lead,
                    tail = tim[i].tail,
                    trIn = if (i > 0) trans[i - 1] else 0.0,
                    trOut = if (i < n - 1) trans[i] else 0.0
                )
                rawImg.recycle()
                prepared.add(p)
            }

            // 2. Encode Video Track
            val totalFrames = max(1, (total * fps).roundToInt())
            val frameA = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val frameB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val frameOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

            encodeVideoTrack(videoOnlyFile, w, h, fps, totalFrames) { frameIdx ->
                val tGlobal = frameIdx.toDouble() / fps

                // Determine active scene(s)
                var si = 0
                while (si < n - 1 && tGlobal >= sceneStarts[si + 1]) {
                    si++
                }
                // Check if we are in transition overlap from scene (si-1) into scene (si)
                if (si > 0 && tGlobal < sceneStarts[si] + trans[si - 1]) {
                    val prev = si - 1
                    val tA = tGlobal - sceneStarts[prev]
                    val tB = tGlobal - sceneStarts[si]
                    val progress = (tB / trans[prev]).coerceIn(0.0, 1.0)
                    renderer.drawFrame(frameA, prepared[prev], tA)
                    renderer.drawFrame(frameB, prepared[si], tB)
                    renderer.renderTransition(frameOut, frameA, frameB, scenes[prev].transition, progress)
                } else {
                    renderer.drawFrame(frameOut, prepared[si], tGlobal - sceneStarts[si])
                }

                if (frameIdx % 10 == 0) {
                    val pct = min(88, (88.0 * frameIdx / totalFrames).toInt())
                    onProgress(
                        JobStatus(
                            state = "running",
                            progress = pct,
                            message = "Menggambar adegan ${si + 1}/$n…"
                        )
                    )
                }
                frameOut
            }

            frameA.recycle()
            frameB.recycle()
            frameOut.recycle()
            prepared.forEach { renderer.releasePrepared(it) }

            // 3. Prepare & Encode Audio Track
            onProgress(JobStatus(state = "running", progress = 90, message = "Menyiapkan audio…"))
            val sampleRate = 44100
            val totalSamples = max(1, (total * sampleRate).roundToInt())
            val mixedLeft = FloatArray(totalSamples)
            val mixedRight = FloatArray(totalSamples)

            for (i in 0 until n) {
                val src = tim[i].src ?: continue
                val (file, st, take) = src
                val pcm = AudioProcessor.decodeSegmentToStereo44k(file, st, take, sampleRate)
                if (pcm.isEmpty()) continue
                val sceneStartSample = (sceneStarts[i] * sampleRate).roundToInt()
                val delaySamples = (tim[i].lead * sampleRate).roundToInt()
                val sceneEndSample = min(totalSamples, ((sceneStarts[i] + tim[i].d) * sampleRate).roundToInt())
                val writeStart = sceneStartSample + delaySamples
                val pcmFrames = pcm.size / 2
                for (f in 0 until pcmFrames) {
                    val dstIdx = writeStart + f
                    if (dstIdx >= sceneEndSample || dstIdx >= totalSamples) break
                    if (dstIdx >= 0) {
                        mixedLeft[dstIdx] += pcm[f * 2] / 32768f
                        mixedRight[dstIdx] += pcm[f * 2 + 1] / 32768f
                    }
                }
            }

            val bgmFile = project.bgm?.let { File(mediaDir, it) }?.takeIf { it.exists() }
            if (bgmFile != null) {
                val bgmDur = AudioProcessor.mediaDuration(bgmFile)
                if (bgmDur > 0.1) {
                    val bgmPcm = AudioProcessor.decodeSegmentToStereo44k(bgmFile, 0.0, bgmDur, sampleRate)
                    val bgmFrames = bgmPcm.size / 2
                    if (bgmFrames > 0) {
                        val vol = settings.musicVolume
                        val fadeInSamples = (1.5 * sampleRate).roundToInt()
                        for (i in 0 until totalSamples) {
                            val bIdx = i % bgmFrames
                            val fadeIn = if (i < fadeInSamples) i.toFloat() / fadeInSamples else 1f
                            val gain = vol * fadeIn
                            mixedLeft[i] += (bgmPcm[bIdx * 2] / 32768f) * gain
                            mixedRight[i] += (bgmPcm[bIdx * 2 + 1] / 32768f) * gain
                        }
                    }
                }
            }

            // Final audio fade-out matching FFmpeg script
            val fadeDurSec = if (bgmFile != null) 1.0 else 0.8
            val fadeStartSample = max(0, ((total - 1.0) * sampleRate).roundToInt())
            val fadeSamples = max(1, (fadeDurSec * sampleRate).roundToInt())
            for (i in fadeStartSample until totalSamples) {
                val gain = (1f - (i - fadeStartSample).toFloat() / fadeSamples).coerceIn(0f, 1f)
                mixedLeft[i] *= gain
                mixedRight[i] *= gain
            }

            val interleaved = ShortArray(totalSamples * 2)
            for (i in 0 until totalSamples) {
                interleaved[i * 2] = (mixedLeft[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                interleaved[i * 2 + 1] = (mixedRight[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            }

            encodeAudioTrack(audioOnlyFile, interleaved, sampleRate)

            // 4. Mux video + audio cleanly into out.mp4
            onProgress(JobStatus(state = "running", progress = 95, message = "Menggabungkan klip & transisi…"))
            muxTracks(videoOnlyFile, audioOnlyFile, outFile)

            onProgress(
                JobStatus(
                    state = "done",
                    progress = 100,
                    message = "Selesai · ${total.roundToInt()} detik · ${w}x${h}",
                    hasVideo = true
                )
            )
        } finally {
            renderer.release()
            workDir.deleteRecursively()
        }
    }

    private fun placeholderImage(sc: ScenePlan, theme: ThemeDef): Bitmap {
        val bmp = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val c1 = hexToColorInt(theme.bg1)
        val c2 = hexToColorInt(theme.bg2)
        val p = Paint()
        for (y in 0 until 1024) {
            val t = y / 1023f
            val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt()
            val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt()
            val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt()
            p.color = Color.rgb(r, g, b)
            c.drawLine(0f, y.toFloat(), 1024f, y.toFloat(), p)
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 70f
            textAlign = Paint.Align.CENTER
        }
        c.drawText("Adegan ${sc.id}", 512f, 512f, tp)
        return bmp
    }

    private fun encodeVideoTrack(
        outFile: File,
        width: Int,
        height: Int,
        fps: Int,
        totalFrames: Int,
        frameProvider: (Int) -> Bitmap
    ) {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, when {
                width >= 1080 -> 6_500_000
                width >= 720 -> 4_000_000
                else -> 2_200_000
            })
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(mime)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        val eglHelper = EglSurfaceRenderer(inputSurface, width, height)
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        fun drainEncoder(endOfStream: Boolean) {
            if (endOfStream) {
                encoder.signalEndOfInputStream()
            }
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!endOfStream) break
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) throw RuntimeException("Format changed twice")
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val encodedData = encoder.getOutputBuffer(outIdx) ?: throw RuntimeException("Null output buffer")
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size != 0) {
                        if (!muxerStarted) throw RuntimeException("Muxer hasn't started")
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }

        try {
            eglHelper.makeCurrent()
            for (i in 0 until totalFrames) {
                val bmp = frameProvider(i)
                eglHelper.drawBitmap(bmp)
                val ptsNs = (i * 1_000_000_000L) / fps
                eglHelper.setPresentationTime(ptsNs)
                eglHelper.swapBuffers()
                drainEncoder(false)
            }
            drainEncoder(true)
        } finally {
            try {
                eglHelper.release()
            } catch (_: Exception) {
            }
            try {
                encoder.stop()
                encoder.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) muxer.stop()
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun encodeAudioTrack(outFile: File, pcmStereo: ShortArray, sampleRate: Int) {
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(mime, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val encoder = MediaCodec.createEncoderByType(mime)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val bufferInfo = MediaCodec.BufferInfo()

        var sampleOffset = 0
        val totalShorts = pcmStereo.size
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (sampleOffset >= totalShorts) {
                            val ptsUs = ((sampleOffset / 2L) * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxShorts = inBuf.remaining() / 2
                            val count = min(maxShorts, totalShorts - sampleOffset)
                            val shortBuf = inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            shortBuf.put(pcmStereo, sampleOffset, count)
                            val ptsUs = ((sampleOffset / 2L) * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            sampleOffset += count
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val outBuf = encoder.getOutputBuffer(outIdx)!!
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size != 0 && muxerStarted) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            try {
                encoder.stop()
                encoder.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) muxer.stop()
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun muxTracks(videoFile: File, audioFile: File, outFile: File) {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            vExt.setDataSource(videoFile.absolutePath)
            vExt.selectTrack(0)
            val vFmt = vExt.getTrackFormat(0)
            val vTrack = muxer.addTrack(vFmt)

            aExt.setDataSource(audioFile.absolutePath)
            aExt.selectTrack(0)
            val aFmt = aExt.getTrackFormat(0)
            val aTrack = muxer.addTrack(aFmt)

            muxer.start()
            val buf = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            while (true) {
                val sz = vExt.readSampleData(buf, 0)
                if (sz < 0) break
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = vExt.sampleTime
                info.flags = vExt.sampleFlags
                muxer.writeSampleData(vTrack, buf, info)
                vExt.advance()
            }
            while (true) {
                val sz = aExt.readSampleData(buf, 0)
                if (sz < 0) break
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = aExt.sampleTime
                info.flags = aExt.sampleFlags
                muxer.writeSampleData(aTrack, buf, info)
                aExt.advance()
            }
        } finally {
            vExt.release()
            aExt.release()
            try {
                muxer.stop()
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Minimal EGL14 + OpenGL ES 2.0 helper that renders an ARGB Bitmap onto a MediaCodec Input Surface
     * with exact presentation timestamps via EGLExt.eglPresentationTimeANDROID.
     */
    private class EglSurfaceRenderer(
        private val surface: Surface,
        private val width: Int,
        private val height: Int
    ) {
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var program = 0
        private var texId = 0
        private var aPos = 0
        private var aTex = 0

        private val quadCoords = floatArrayOf(
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f,
            -1f, 1f, 0f, 0f,
            1f, 1f, 1f, 0f
        )
        private val vertexBuf: FloatBuffer = ByteBuffer
            .allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(quadCoords)
                position(0)
            }

        init {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0)
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfaceAttribs, 0)
        }

        fun makeCurrent() {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            initGl()
        }

        private fun initGl() {
            val vs = """
                attribute vec2 aPos;
                attribute vec2 aTex;
                varying vec2 vTex;
                void main() {
                    gl_Position = vec4(aPos, 0.0, 1.0);
                    vTex = aTex;
                }
            """.trimIndent()
            val fs = """
                precision mediump float;
                varying vec2 vTex;
                uniform sampler2D uTex;
                void main() {
                    gl_FragColor = texture2D(uTex, vTex);
                }
            """.trimIndent()
            val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
            val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vShader)
            GLES20.glAttachShader(program, fShader)
            GLES20.glLinkProgram(program)
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aTex = GLES20.glGetAttribLocation(program, "aTex")

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            texId = textures[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            return shader
        }

        fun drawBitmap(bmp: Bitmap) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(program)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)

            vertexBuf.position(0)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertexBuf)
            vertexBuf.position(2)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertexBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        fun setPresentationTime(ns: Long) {
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ns)
        }

        fun swapBuffers() {
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            surface.release()
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }
}

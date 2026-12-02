package com.example

import com.example.media.AudioProcessor
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.StyleConfig
import com.example.model.finalPrompt
import com.example.model.speechWeights
import com.example.model.wordsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioLogicTest {

    @Test
    fun `speechWeights applies punctuation pauses`() {
        val (words, weights) = speechWeights("Halo, dunia! Apa kabar?")
        assertEquals(4, words.size)
        assertEquals(4, wordsOf("Halo, dunia! Apa kabar?"))
        assertTrue(weights[0] < weights[1])
        assertTrue(weights[3] > weights[2])
    }

    @Test
    fun `finalPrompt preserves character consistency and style`() {
        val plan = StoryPlan(
            title = "Penjaga Mercusuar",
            theme = "melankolis",
            style = StyleConfig(
                key = "storybook",
                prompt = StudioConstants.IMG_STYLES["storybook"]!!.prompt,
                extra = "deep blue and amber"
            ),
            characters = listOf(StoryCharacter("Pak Tua", "old man in yellow raincoat")),
            scenes = listOf(
                ScenePlan(
                    id = 1,
                    title = "Malam Badai",
                    narration = "Lampu mercusuar terus menyala menembus kabut.",
                    headline = "Malam *penuh harap*",
                    imagePrompt = "Old lighthouse keeper looking at stormy sea",
                    characters = listOf("Pak Tua"),
                    fx = listOf("rain", "lightning"),
                    grade = "night"
                )
            )
        )

        val prompt = finalPrompt(plan, plan.scenes.first())
        assertTrue(prompt.contains("Pak Tua: old man in yellow raincoat"))
        assertTrue(prompt.contains("deep blue and amber"))
        assertTrue(prompt.contains("watercolor children's storybook"))
        assertTrue(prompt.contains("no text, no letters, no watermark"))
    }

    @Test
    fun `tts voices and theme styles are complete`() {
        assertEquals(setOf("female", "male"), StudioConstants.TTS_VOICES.keys)
        assertEquals("Perempuan", StudioConstants.TTS_VOICES["female"]?.first)
        assertEquals("Laki-laki", StudioConstants.TTS_VOICES["male"]?.first)
        StudioConstants.THEMES.keys.forEach { themeKey ->
            assertTrue(
                "Missing voice style for $themeKey",
                !StudioConstants.THEME_VOICE_STYLES[themeKey].isNullOrBlank()
            )
        }
    }

    @Test
    fun `wrapPcmAsWav produces valid RIFF header`() {
        val pcm = ByteArray(4800) { (it % 127).toByte() }
        val wav = AudioProcessor.wrapPcmAsWav(pcm, sampleRate = 24000, channels = 1, bitsPerSample = 16)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun `openRouter image config and presets are valid`() {
        val cfg = com.example.model.OpenRouterImageConfig()
        assertTrue(StudioConstants.OR_IMAGE_MODELS.isNotEmpty())
        assertTrue(cfg.model in StudioConstants.OR_IMAGE_MODELS)
    }

    @Test
    fun `normalizeTtsPcm trims outer silence and balances loudness`() {
        val sampleRate = 24000
        val totalFrames = sampleRate // 1.0s
        val pcm = ByteArray(totalFrames * 2)
        // Put quiet speech-like tone in middle [0.25s .. 0.75s) with peak 1200
        for (f in (sampleRate / 4) until (sampleRate * 3 / 4)) {
            val v = (kotlin.math.sin(2.0 * kotlin.math.PI * 220.0 * f / sampleRate) * 1200.0).toInt()
            pcm[f * 2] = (v and 0xFF).toByte()
            pcm[f * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        val normalized = AudioProcessor.normalizeTtsPcm(pcm, sampleRate = sampleRate, channels = 1)
        assertTrue("Normalized PCM should trim excess silence", normalized.size in 1000 until pcm.size)
        assertEquals("PCM length must stay 16-bit frame aligned", 0, normalized.size % 2)
        var maxSample = 0
        for (i in 0 until normalized.size / 2) {
            val s = ((normalized[i * 2].toInt() and 0xFF) or (normalized[i * 2 + 1].toInt() shl 8)).toShort().toInt()
            val absS = kotlin.math.abs(s)
            if (absS > maxSample) maxSample = absS
        }
        assertTrue("Normalized active level should be amplified cleanly", maxSample > 1200)
        assertTrue("Normalized peak should respect headroom", maxSample <= 30000)

        // All-silence input should not crash and stays intact or non-negative
        val silent = ByteArray(2400)
        val normSilent = AudioProcessor.normalizeTtsPcm(silent, sampleRate = sampleRate, channels = 1)
        assertEquals(silent.size, normSilent.size)
    }

    @Test
    fun `reelsStrategy and Facebook Reels research prompts are configured`() {
        val emptyStrategy = com.example.model.ReelsStrategy()
        assertEquals(false, emptyStrategy.hasContent)

        val populated = com.example.model.ReelsStrategy(
            angle = "Sudut pandang reflektif soal waktu",
            hookConcept = "Berhenti sebentar, kapan terakhir kali kamu diam?",
            retentionPlan = "Open loop tentang penyesalan kecil di akhir hari",
            engagementTrigger = "Tanyakan hal apa yang paling ingin diulang penonton",
            caption = "Kadang kita terlalu sibuk sampai lupa hidup. Menurutmu apa? #filosofi #reels"
        )
        assertTrue(populated.hasContent)

        val plan = StoryPlan(title = "Nilai Waktu", reelsStrategy = populated)
        assertEquals(populated, plan.reelsStrategy)

        assertTrue(StudioConstants.REELS_RESEARCH_SYS.contains("hook_concept"))
        assertTrue(StudioConstants.REELS_RESEARCH_SYS.contains("retention_plan"))
        assertTrue(StudioConstants.REELS_RESEARCH_SYS.contains("engagement_trigger"))
        assertTrue(StudioConstants.REELS_RESEARCH_SYS.contains("caption"))
        assertTrue(StudioConstants.PLAN_SYS.contains("reels_strategy"))
        assertTrue(StudioConstants.IDEA_SYS.contains("Facebook Reels"))
    }
}

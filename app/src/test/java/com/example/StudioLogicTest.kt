package com.example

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
}

package de.viva.training

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportDraftUiRotationInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun kleinerEntwurfUeberstehtEchteActivityRecreation() {
        val draft = "{\"schema\":\"viva-training-plan@1\",\"note\":\"Rotation\"}"
        composeRule.onNodeWithContentDescription("Trainingsplan als JSON-Text importieren")
            .performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement(draft)
        composeRule.waitForIdle()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher("EditableText entspricht dem Importentwurf") { node ->
                node.config.getOrNull(SemanticsProperties.EditableText)?.text == draft
            }
        )
        composeRule.onNodeWithText("Abbrechen").performClick()
    }
}

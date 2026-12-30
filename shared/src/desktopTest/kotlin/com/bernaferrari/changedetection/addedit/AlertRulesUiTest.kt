package com.bernaferrari.changedetection.addedit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.bernaferrari.changedetection.detection.AlertCondition
import com.bernaferrari.changedetection.detection.AlertInput
import com.bernaferrari.changedetection.detection.AlertRules
import com.bernaferrari.changedetection.ui.theme.ChangeDetectionTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AlertRulesUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aConditionCanBeAddedEditedAndRemoved() {
        var rules by mutableStateOf(AlertRules())
        compose.setContent {
            ChangeDetectionTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.size(400.dp, 700.dp)) { AlertRulesFields(rules, enabled = true) { rules = it } }
            }
        }
        compose.onNodeWithText("Add condition").performClick()
        compose.onNodeWithText("Current text").performClick()
        compose.onNodeWithText("Added text").performClick()
        compose.onNodeWithText("contains").performClick()
        compose.onNodeWithText("doesn’t contain").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Oak Street")
        compose.runOnIdle { assertEquals(AlertRules(conditions = listOf(AlertCondition(AlertInput.ADDED, contains = false, phrase = "Oak Street"))), rules) }

        compose.onNodeWithText("Any matches").assertDoesNotExist()
        compose.onNodeWithText("Add condition").performClick()
        compose.onNodeWithText("Any matches").assertIsDisplayed()
        compose.onNodeWithText("All match").performClick()
        compose.runOnIdle { assertEquals(true, rules.matchAll) }

        compose.runOnIdle { rules = rules.copy(conditions = rules.conditions.take(1)) }
        compose.onNodeWithContentDescription("Remove condition").performClick()
        compose.runOnIdle { assertEquals(emptyList<AlertCondition>(), rules.conditions) }
    }
}

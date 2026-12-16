package br.com.jarvis.assistant

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag

fun SemanticsNodeInteraction.textValue(): String {
    val node = fetchSemanticsNode()
    val parts = node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
    val editable = node.config.getOrElse(SemanticsProperties.EditableText) { null }?.text
    return (parts + listOfNotNull(editable)).joinToString(" ")
}

fun ComposeTestRule.tagText(tag: String): String = onNodeWithTag(tag, useUnmergedTree = true).textValue()

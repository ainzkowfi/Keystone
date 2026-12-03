package com.example

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import com.example.core.autofill.AssistStructureClassifier
import com.example.core.autofill.ClassifiedFieldType
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistStructureClassifierTest {

    @Test
    fun `explicit autofillHints classify username password and newPassword`() {
        assertEquals(
            ClassifiedFieldType.USERNAME,
            AssistStructureClassifier.classifyNode(
                autofillHints = arrayOf(View.AUTOFILL_HINT_USERNAME),
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = 0,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = null,
                hint = null,
                contentDescription = null
            )
        )
        assertEquals(
            ClassifiedFieldType.NEW_PASSWORD,
            AssistStructureClassifier.classifyNode(
                autofillHints = arrayOf("newPassword"),
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                imeOptions = 0,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = null,
                hint = null,
                contentDescription = null
            )
        )
    }

    @Test
    fun `search bars browser url bars and chat inputs are ignored`() {
        assertEquals(
            ClassifiedFieldType.IGNORED,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = EditorInfo.IME_ACTION_SEARCH,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = "search_input",
                hint = "Search accounts",
                contentDescription = null
            )
        )
        assertEquals(
            ClassifiedFieldType.IGNORED,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = EditorInfo.IME_ACTION_SEND,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = "chat_message_box",
                hint = "Message",
                contentDescription = null
            )
        )
        assertEquals(
            ClassifiedFieldType.IGNORED,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                imeOptions = 0,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = "url_bar",
                hint = "Search or type web address",
                contentDescription = null
            )
        )
    }

    @Test
    fun `html metadata and chrome attributes classify web inputs accurately`() {
        assertEquals(
            ClassifiedFieldType.PASSWORD,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = 0,
                htmlTag = "input",
                htmlAttributes = mapOf("type" to "password", "autocomplete" to "current-password"),
                idEntry = null,
                hint = null,
                contentDescription = null
            )
        )
        assertEquals(
            ClassifiedFieldType.USERNAME,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = 0,
                htmlTag = "input",
                htmlAttributes = mapOf("type" to "text", "name" to "identifier", "placeholder" to "Email or username"),
                idEntry = null,
                hint = null,
                contentDescription = null
            )
        )
        assertEquals(
            ClassifiedFieldType.USERNAME,
            AssistStructureClassifier.classifyNode(
                autofillHints = null,
                inputType = InputType.TYPE_CLASS_TEXT,
                imeOptions = 0,
                htmlTag = null,
                htmlAttributes = emptyMap(),
                idEntry = "compose_email",
                hint = "Work email",
                contentDescription = null
            )
        )
    }
}

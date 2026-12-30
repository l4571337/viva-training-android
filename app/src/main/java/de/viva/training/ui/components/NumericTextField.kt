package de.viva.training.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

@Composable
fun NumericTextField(
    value: String,
    storedText: String,
    label: String,
    onDraftChange: (String) -> Unit,
    onValidChange: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    decimal: Boolean = false,
    placeholder: String? = null
) {
    var focused by remember { mutableStateOf(false) }

    fun isAllowed(text: String): Boolean {
        if (text.length > 12) return false
        return if (decimal) {
            text.matches(Regex("^\\d*[.,]?\\d*$"))
        } else {
            text.all { it.isDigit() }
        }
    }

    fun isParseable(text: String): Boolean {
        if (text.isBlank()) return true
        return if (decimal) {
            text.replace(',', '.').toDoubleOrNull()?.isFinite() == true
        } else {
            text.toIntOrNull() != null
        }
    }

    LaunchedEffect(storedText) {
        if (!focused && value != storedText) onDraftChange(storedText)
    }

    OutlinedTextField(
        value = value,
        onValueChange = { newValue ->
            if (isAllowed(newValue)) {
                onDraftChange(newValue)
                if (isParseable(newValue)) onValidChange()
            }
        },
        modifier = modifier.onFocusChanged { state ->
            focused = state.isFocused
            if (!focused && !isParseable(value)) onDraftChange(storedText)
        },
        enabled = enabled,
        readOnly = !enabled,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Done
        )
    )
}

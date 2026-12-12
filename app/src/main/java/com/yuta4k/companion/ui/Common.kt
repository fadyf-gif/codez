package com.yuta4k.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

val LANGS = listOf(
    "en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
    "pt-PT" to "Portuguese", "pt-BR" to "Portuguese (BR)", "ar" to "Arabic", "tr" to "Turkish",
    "ru" to "Russian", "nl" to "Dutch", "pl" to "Polish", "zh-CN" to "Chinese (Simplified)",
    "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi", "fa" to "Persian", "he" to "Hebrew"
)

@Composable
fun LangPicker(value: String, onChange: (String) -> Unit, label: String = "Language") {
    var open by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Box {
            OutlinedButton(onClick = { open = true }) { Text(LANGS.firstOrNull { it.first == value }?.second ?: value) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                LANGS.forEach { (code, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { onChange(code); open = false })
                }
            }
        }
    }
}

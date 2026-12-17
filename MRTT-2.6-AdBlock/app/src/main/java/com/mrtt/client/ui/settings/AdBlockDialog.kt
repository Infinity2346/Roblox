package com.mrtt.client.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mrtt.client.AdBlock

@Composable
internal fun AdBlockDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val filter = remember(context) { AdBlock(context.filesDir) }
    MrttDialog(
        onDismissRequest = onClose,
        title = { Text("AdBlock") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                AdBlockContent(filter)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}

package com.luckst4r.cardscanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.luckst4r.cardscanner.CardScannerApp

private val SEGMENTS = listOf("auto", "baseball", "football", "basketball", "hockey", "pokemon")

@Composable
fun SettingsScreen(app: CardScannerApp) {
    val s by app.settings.settings.collectAsState()
    var key by remember { mutableStateOf(s.cardSightApiKey) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Identification", style = MaterialTheme.typography.titleMedium)
        Text("Cards are identified by CardSight AI. Get a free API key at cardsight.ai and paste it here.")
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; app.settings.update { st -> st.copy(cardSightApiKey = it) } },
            label = { Text("CardSight API key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Sport or game. \"Any\" works for mixed boxes, sports and Pokemon together. Pick one when a box holds a single sport or only Pokemon; it can be more accurate.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SEGMENTS.forEach { seg ->
                FilterChip(
                    selected = s.segment == seg,
                    onClick = { app.settings.update { it.copy(segment = seg) } },
                    label = { Text(if (seg == "auto") "Any" else seg.replaceFirstChar { it.uppercase() }) },
                )
            }
        }

        Text("Storage", style = MaterialTheme.typography.titleMedium)
        Text("New scans go into this box. Each card gets the next slot, and its SKU (e.g. B003-0147) says where it is.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { app.settings.update { it.copy(boxNumber = (it.boxNumber - 1).coerceAtLeast(1)) } }) { Text("-") }
            Text("Box ${s.boxNumber}", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { app.settings.update { it.copy(boxNumber = it.boxNumber + 1) } }) { Text("+") }
        }

        Text("Capture", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(s.autoCapture, { v -> app.settings.update { it.copy(autoCapture = v) } })
            Text("  Hands-free: take a photo when a new card settles")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(s.captureBacks, { v -> app.settings.update { it.copy(captureBacks = v) } })
            Text("  Photograph backs too (flip each card after its front)")
        }
        Text("Wait before capture: ${s.settleMillis} ms (longer is safer, shorter is faster)")
        Slider(
            value = s.settleMillis.toFloat(),
            onValueChange = { v -> app.settings.update { it.copy(settleMillis = (v / 50).toLong() * 50) } },
            valueRange = 250f..2000f,
        )
        Text("Volume buttons also take a photo on the Scan tab.", style = MaterialTheme.typography.bodySmall)
    }
}

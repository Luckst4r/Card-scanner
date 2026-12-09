package com.luckst4r.cardscanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luckst4r.cardscanner.data.CardCategory
import com.luckst4r.cardscanner.data.Conditions
import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.pricing.PriceRules
import com.luckst4r.cardscanner.scan.ScanRepository
import java.io.File

/** Check and correct one card. Saving marks it as checked. */
@Composable
fun EditCardDialog(
    card: ScannedCard,
    photoDir: File,
    onDismiss: () -> Unit,
    onSave: (ScannedCard) -> Unit,
    onDelete: () -> Unit,
) {
    var c by remember(card.id) { mutableStateOf(card) }
    val suggestions = remember(card.id) { ScanRepository.decodeSuggestions(card.suggestionsJson) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${card.sku}  ${card.storageLocation}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Thumbnail(File(photoDir, card.frontImage), 140)
                    if (card.backImage.isNotBlank()) Thumbnail(File(photoDir, card.backImage), 140)
                }
                Text(statusLabel(card))
                if (suggestions.isNotEmpty()) {
                    Text("Other possible matches:")
                    suggestions.forEach { s ->
                        TextButton(onClick = {
                            c = c.copy(
                                playerName = s.playerName, year = s.year, manufacturer = s.manufacturer,
                                setName = s.setName, subsetInsert = s.subsetInsert, cardNumber = s.cardNumber,
                                catalogCardId = s.catalogCardId,
                                // A different card: look its price up again.
                                parallelId = "", marketValue = null, priceSales = 0, priceSource = "", priceDate = "",
                            )
                        }) { Text(s.label()) }
                    }
                }
                Text("Category")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(CardCategory.SPORTS, CardCategory.POKEMON).forEach { cat ->
                        FilterChip(selected = c.category == cat, onClick = { c = c.copy(category = cat) }, label = { Text(cat) })
                    }
                }
                val isSports = c.category == CardCategory.SPORTS
                Field(if (isSports) "Player" else "Card name", c.playerName) { c = c.copy(playerName = it) }
                Field("Year", c.year) { c = c.copy(year = it) }
                Field("Manufacturer", c.manufacturer) { c = c.copy(manufacturer = it) }
                Field("Set", c.setName) { c = c.copy(setName = it) }
                Field("Subset / insert", c.subsetInsert) { c = c.copy(subsetInsert = it) }
                Field("Card number", c.cardNumber) { c = c.copy(cardNumber = it) }
                Field("Parallel or finish (e.g. Reverse Holo)", c.parallel) { c = c.copy(parallel = it) }
                Field("Serial number (e.g. 23/99)", c.serialNumber) { c = c.copy(serialNumber = it) }
                if (isSports) {
                    Field("Team", c.team) { c = c.copy(team = it) }
                    Field("Sport", c.sport) { c = c.copy(sport = it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.rookie, { c = c.copy(rookie = it) }); Text("Rookie")
                        Checkbox(c.autograph, { c = c.copy(autograph = it) }); Text("Auto")
                        Checkbox(c.relic, { c = c.copy(relic = it) }); Text("Relic")
                    }
                } else {
                    Field("Rarity", c.rarity) { c = c.copy(rarity = it) }
                    Field("Language (en, ja, ...)", c.language) { c = c.copy(language = it) }
                }
                Text("Condition")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Conditions.ALL.forEach { cond ->
                        FilterChip(selected = c.condition == cond, onClick = { c = c.copy(condition = cond) }, label = { Text(cond) })
                    }
                }
                Field("Notes", c.notes) { c = c.copy(notes = it) }
                Text("Title: ${c.suggestedTitle()}")
                Text(priceLabel(c))
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(c.copy(status = ScanStatus.CONFIRMED, errorMessage = null)) }) { Text("Save as checked") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                    Text(if (confirmDelete) "Tap again to delete" else "Delete")
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
    )
}

/** e.g. "Market $4.00 (12 sales) · est $2.40 at Excellent · list $1.99 · lot". */
fun priceLabel(card: ScannedCard): String {
    if (card.priceDate.isBlank()) {
        return if (card.catalogCardId.isBlank()) "No price: card not matched to the catalog" else "Price: looking up"
    }
    val market = card.marketValue ?: return "No price: ${card.priceSource}"
    val est = card.estimatedValue ?: market
    val sales = if (card.priceSales > 0) "${card.priceSales} sales" else "asking prices only"
    return "Market $%.2f ($sales) · est $%.2f at ${card.condition} · list $%.2f · ${PriceRules.tier(est, card.condition)}"
        .format(market, est, PriceRules.listPrice(est))
}

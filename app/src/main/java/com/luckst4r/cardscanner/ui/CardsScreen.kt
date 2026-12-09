package com.luckst4r.cardscanner.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.luckst4r.cardscanner.CardScannerApp
import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.export.SpreadsheetExporter
import com.luckst4r.cardscanner.scan.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Filter(val label: String, val statuses: List<ScanStatus>) {
    ALL("All", ScanStatus.entries),
    REVIEW("Needs review", listOf(ScanStatus.NEEDS_REVIEW, ScanStatus.NO_MATCH)),
    ERRORS("Errors", listOf(ScanStatus.ERROR, ScanStatus.PENDING)),
    DONE("Identified", listOf(ScanStatus.IDENTIFIED, ScanStatus.CONFIRMED)),
}

@Composable
fun CardsScreen(app: CardScannerApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = app.database.cards()
    var filter by remember { mutableStateOf(Filter.ALL) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ScannedCard?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    val cards by remember(filter, query) { dao.observe(filter.statuses, query.trim(), 300) }
        .collectAsState(initial = emptyList())
    val counts by dao.observeCounts().collectAsState(initial = emptyList())
    val unpriced by dao.observeUnpricedCount().collectAsState(initial = 0)
    val priceError by app.prices.lastError.collectAsState()

    /** Streams every card in id order, a page at a time, so 100k rows never sit in memory. */
    fun allCards(): Sequence<ScannedCard> = sequence {
        var after = 0L
        while (true) {
            val page = runBlocking { dao.page(after, 500) }
            if (page.isEmpty()) break
            yieldAll(page)
            after = page.last().id
        }
    }

    val xlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Writing spreadsheet..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)!!.use { SpreadsheetExporter.writeXlsx(allCards(), it) }
                }
            }
            busy = null
            Toast.makeText(
                context,
                result.fold({ "Saved $it cards" }, { "Export failed: ${it.message}" }),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Zipping photos..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)!!.use {
                        SpreadsheetExporter.writePhotosZip(allCards(), app.scans.photoDir, it)
                    }
                }
            }
            busy = null
            Toast.makeText(context, result.fold({ "Photos saved" }, { "Export failed: ${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        val total = counts.sumOf { it.count }
        val byStatus = counts.associate { it.status to it.count }
        Text(
            "$total cards. Identified ${(byStatus[ScanStatus.IDENTIFIED] ?: 0) + (byStatus[ScanStatus.CONFIRMED] ?: 0)}, " +
                "need review ${(byStatus[ScanStatus.NEEDS_REVIEW] ?: 0) + (byStatus[ScanStatus.NO_MATCH] ?: 0)}, " +
                "waiting ${byStatus[ScanStatus.PENDING] ?: 0}, errors ${byStatus[ScanStatus.ERROR] ?: 0}",
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            Button(onClick = { xlsxLauncher.launch("cards-$stamp.xlsx") }) { Text("Export Excel") }
            OutlinedButton(onClick = { zipLauncher.launch("card-photos-$stamp.zip") }) { Text("Export photos") }
            OutlinedButton(onClick = { app.scans.retryErrors() }) { Text("Retry errors") }
            OutlinedButton(onClick = { app.prices.run() }) { Text("Look up prices") }
            OutlinedButton(onClick = { app.prices.refreshAll() }) { Text("Refresh all prices") }
        }
        if (unpriced > 0) Text("$unpriced cards waiting for a price")
        priceError?.let { Text("Pricing stopped: $it", color = MaterialTheme.colorScheme.error) }
        busy?.let { Text(it, modifier = Modifier.padding(top = 4.dp)) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Filter.entries.forEach { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search SKU, player, set or year") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(cards, key = { it.id }) { card ->
                CardRow(card, app.scans.photoDir) { editing = card }
                HorizontalDivider()
            }
        }
    }

    editing?.let { card ->
        EditCardDialog(
            card = card,
            photoDir = app.scans.photoDir,
            onDismiss = { editing = null },
            onSave = { updated ->
                editing = null
                scope.launch(Dispatchers.IO) {
                    dao.update(updated)
                    app.prices.run()
                }
            },
            onDelete = {
                editing = null
                scope.launch(Dispatchers.IO) { app.scans.delete(card) }
            },
        )
    }
}

@Composable
private fun CardRow(card: ScannedCard, photoDir: File, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(File(photoDir, card.frontImage), 56)
        Column(Modifier.padding(start = 10.dp)) {
            Text(card.suggestedTitle().ifBlank { "Unknown card" }, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${card.sku}  ${statusLabel(card)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(priceLabel(card), style = MaterialTheme.typography.bodySmall)
        }
    }
}

fun statusLabel(card: ScannedCard): String = when (card.status) {
    ScanStatus.PENDING -> "Identifying"
    ScanStatus.IDENTIFIED -> "Identified (${card.confidence})"
    ScanStatus.NEEDS_REVIEW -> "Check this (${card.confidence.ifBlank { "set only" }} confidence)"
    ScanStatus.NO_MATCH -> "No match" + (card.errorMessage?.let { ": $it" } ?: "")
    ScanStatus.ERROR -> "Error: ${card.errorMessage}"
    ScanStatus.CONFIRMED -> "Checked by you"
}

@Composable
fun Thumbnail(file: File, sizeDp: Int) {
    val bitmap by produceState<Bitmap?>(null, file.path) {
        value = withContext(Dispatchers.IO) { ImageUtils.thumbnail(file) }
    }
    Box(Modifier.size(sizeDp.dp)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

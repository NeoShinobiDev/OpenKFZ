package com.openkfz.app.ui.files

import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.openkfz.app.files.documentsDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")

private fun formatSize(bytes: Long): String {

    if (bytes < 1024) return "$bytes B"

    val kb = bytes / 1024.0

    if (kb < 1024) return "%.1f KB".format(kb)

    return "%.1f MB".format(kb / 1024.0)

}

private fun listDocumentFiles(root: File): List<File> {
    if (!root.exists()) return emptyList()
    val out = mutableListOf<File>()
    root.walkTopDown().forEach { f ->
        if (f.isFile) out.add(f)
    }
    return out.sortedByDescending { it.lastModified() }
}


private fun saveJpegAsPdf(src: File, out: java.io.OutputStream) {
    val boundsOpts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(src.absolutePath, boundsOpts)
    var sample = 1
    while (boundsOpts.outWidth / sample > 2000 || boundsOpts.outHeight / sample > 2000) {
        sample *= 2
    }
    val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = android.graphics.BitmapFactory.decodeFile(src.absolutePath, decodeOpts)
        ?: throw IllegalStateException("Bild nicht lesbar")

    val doc = android.graphics.pdf.PdfDocument()
    try {
        val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas
        val pageW = pageInfo.pageWidth.toFloat()
        val pageH = pageInfo.pageHeight.toFloat()
        val scale = kotlin.math.min(pageW / bitmap.width.toFloat(), pageH / bitmap.height.toFloat())
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = (pageW - dw) / 2f
        val top = (pageH - dh) / 2f
        val dest = android.graphics.RectF(left, top, left + dw, top + dh)
        canvas.drawBitmap(bitmap, null, dest, null)
        doc.finishPage(page)
        doc.writeTo(out)
    } finally {
        doc.close()
        bitmap.recycle()
    }
}

@Composable
fun FileManagerScreen(){

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var files by remember {
        mutableStateOf(listDocumentFiles(documentsDir(context)))
    }

    var previewFile by remember { mutableStateOf<File?>(null) }
    var fileToDelete by remember { mutableStateOf<File?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pendingPdfFile by remember { mutableStateOf<File?>(null) }

    fun refresh() {
        files = listDocumentFiles(documentsDir(context))
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val src = pendingPdfFile
        pendingPdfFile = null
        if (uri == null || src == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        saveJpegAsPdf(src, out)
                    } ?: throw IllegalStateException("Keine Ausgabe")
                }
                statusMessage = "PDF gespeichert."
            } catch (e: Exception) {
                statusMessage = "PDF fehlgeschlagen: ${e.message ?: "unbekannt"}"
            }
        }
    }

    Column {

        Text(
            text = "Dateien",
            style = MaterialTheme.typography.titleLarge
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = documentsDir(context).absolutePath,
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {

                val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.GERMANY)
                val file = File(documentsDir(context), "test_${dateFormat.format(Date())}.txt")

                try {
                    file.writeText("Testdatei, erstellt am ${Date()}")
                    refresh()
                } catch (e: Exception) {
                    statusMessage = "Erstellen fehlgeschlagen: ${e.message}"
                }

            }
        ) {
            Text("Testdatei erstellen")
        }

        statusMessage?.let {
            Spacer(Modifier.height(8.dp))
            Text(text = it, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(16.dp))

        if (files.isEmpty()) {

            Text("Noch keine Dateien vorhanden.")

        } else {

            Text(
                text = "${files.size} Datei(en)",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(Modifier.height(8.dp))

            LazyColumn {

                items(files) { file ->

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { previewFile = file }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {

                        Column(modifier = Modifier.weight(1f)) {

                            Text(text = file.relativeTo(documentsDir(context)).path, style = MaterialTheme.typography.bodyLarge)

                            Text(
                                text = formatSize(file.length()),
                                style = MaterialTheme.typography.bodySmall
                            )

                            if (file.extension.lowercase() in IMAGE_EXTENSIONS) {
                                TextButton(onClick = {
                                    pendingPdfFile = file
                                    createPdfLauncher.launch(file.nameWithoutExtension + ".pdf")
                                }) {
                                    Text("Als PDF speichern")
                                }
                            }

                        }

                        IconButton(
                            onClick = { fileToDelete = file }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Löschen")
                        }

                    }

                    HorizontalDivider()

                }

            }

        }

    }

    fileToDelete?.let { file ->

        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Datei wirklich löschen?") },
            text = { Text("\"${file.name}\" wird unwiderruflich gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    file.delete()
                    refresh()
                    fileToDelete = null
                }) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Abbrechen")
                }
            }
        )

    }

    previewFile?.let { file ->

        AlertDialog(
            onDismissRequest = { previewFile = null },
            title = { Text(file.name) },
            text = {

                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {

                    if (file.extension.lowercase() in IMAGE_EXTENSIONS) {

                        val bitmap = remember(file) {
                            BitmapFactory.decodeFile(file.absolutePath)
                        }

                        if (bitmap != null) {

                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = file.name,
                                modifier = Modifier.fillMaxWidth()
                            )

                        } else {

                            Text("Bild konnte nicht geladen werden.")

                        }

                    } else {

                        Text(
                            text = try {
                                file.readText()
                            } catch (e: Exception) {
                                "Keine Textvorschau verfügbar."
                            }
                        )

                    }

                }

            },
            confirmButton = {
                TextButton(onClick = { previewFile = null }) {
                    Text("Schließen")
                }
            }
        )

    }

}

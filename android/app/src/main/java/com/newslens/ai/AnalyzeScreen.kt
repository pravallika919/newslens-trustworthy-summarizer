package com.newslens.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
internal fun AnalyzeScreen(
    server: String,
    clientId: String,
    onOpenSettings: () -> Unit,
    article: String,
    onArticle: (String) -> Unit,
    sourceName: String,
    onSourceName: (String) -> Unit,
    documentLabel: String?,
    onDocumentLabel: (String?) -> Unit,
    loading: Boolean,
    onLoading: (Boolean) -> Unit,
    error: String?,
    onError: (String?) -> Unit,
    status: String?,
    onStatus: (String?) -> Unit,
    onResult: (Analysis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progressText by remember { mutableStateOf("Reading the document…") }

    fun readDocument(uri: Uri) {
        scope.launch {
            onError(null)
            onStatus(null)
            onLoading(true)
            progressText = "Reading the document…"
            try {
                val payload = withContext(Dispatchers.IO) {
                    val name = queryName(context, uri) ?: "document"
                    val mime = context.contentResolver.getType(uri) ?: ""
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw ApiException("This file could not be opened.")
                    if (bytes.size > 10 * 1024 * 1024) {
                        throw ApiException("This file is larger than 10 MB.")
                    }
                    Triple(name, mime, bytes)
                }
                progressText = "Taking the text out of the file…"
                val extracted = withContext(Dispatchers.IO) {
                    Api.extract(server, payload.first, payload.second, payload.third)
                }
                onArticle(extracted.text)
                onSourceName(extracted.filename)
                onDocumentLabel(
                    buildString {
                        append(extracted.kind.uppercase())
                        if (extracted.pages > 0) append(" · ${extracted.pages} pages")
                        append(" · ${extracted.words} words")
                    },
                )
                onStatus("Text extracted. Check the text below, then summarize.")
            } catch (e: Exception) {
                onDocumentLabel(null)
                onError(e.message ?: "The file could not be read.")
            } finally {
                onLoading(false)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) readDocument(uri) }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                "Check a summary, then check the news.",
                style = MaterialTheme.typography.headlineLarge,
                color = Palette.Ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "The app writes a summary, links each summary statement to the exact article " +
                    "sentences, and gives a summary trust score. A second stage checks the " +
                    "article's own facts against independent outside sources.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        item {
            Panel {
                SectionHead("1 · Upload the article", "PDF · DOCX · TXT")
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = Color(0xFFFBF8F0),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Palette.Line, RoundedCornerShape(10.dp))
                        .clickable(enabled = !loading) {
                            picker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain",
                                ),
                            )
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Choose a document",
                            style = MaterialTheme.typography.titleMedium,
                            color = Palette.Green2,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Files up to 10 MB. Text is read in memory and no file copy is kept.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (documentLabel != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFBF8F0), RoundedCornerShape(9.dp))
                            .border(1.dp, Palette.Line, RoundedCornerShape(9.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                sourceName.ifBlank { "Document" },
                                style = MaterialTheme.typography.titleMedium,
                                color = Palette.Ink,
                            )
                            Text(documentLabel ?: "", fontSize = 12.sp, color = Palette.Muted)
                        }
                        TextButton(onClick = {
                            onDocumentLabel(null)
                            onSourceName("")
                            onArticle("")
                            onStatus(null)
                        }) {
                            Text("Remove", color = Palette.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Palette.Line)
                Text(
                    "  or paste the text  ",
                    fontSize = 11.sp,
                    color = Palette.Muted,
                    letterSpacing = 0.8.sp,
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = Palette.Line)
            }
        }

        item {
            Panel {
                SectionHead("2 · Paste article text", "Optional")
                Spacer(Modifier.height(6.dp))
                Text(
                    "Use this to check only one part of an article.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = article,
                    onValueChange = {
                        onArticle(it)
                        if (documentLabel != null) onSourceName(sourceName)
                    },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = {
                        Text(
                            "Paste at least 120 characters. Paste the whole article or one section.",
                            fontSize = 14.sp,
                            color = Palette.Muted,
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors(),
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${article.trim().split(Regex("\\s+")).count { it.isNotBlank() }} words",
                        fontSize = 12.sp,
                        color = Palette.Muted,
                    )
                    TextButton(onClick = {
                        onArticle("")
                        onSourceName("")
                        onDocumentLabel(null)
                        onStatus(null)
                        onError(null)
                    }) {
                        Text("Clear", color = Palette.Muted, fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            if (error != null) {
                Surface(
                    color = Palette.RedBg,
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(11.dp)) {
                        Text(
                            error,
                            color = Palette.Red,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(
                            onClick = onOpenSettings,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text("Server settings", color = Palette.Red, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Button(
                onClick = {
                    if (article.trim().length < 120) {
                        onError("Add more text. You need at least 120 characters.")
                        return@Button
                    }
                    scope.launch {
                        onError(null)
                        onStatus(null)
                        onLoading(true)
                        progressText = "Writing the summary, then checking each claim…"
                        try {
                            val data = withContext(Dispatchers.IO) {
                                Api.analyze(
                                    server,
                                    article.trim(),
                                    sourceName.ifBlank { "Pasted text" },
                                    clientId,
                                )
                            }
                            onResult(data)
                        } catch (e: Exception) {
                            onError(e.message ?: "The analysis failed. Try again.")
                        } finally {
                            onLoading(false)
                        }
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Green,
                    contentColor = Color(0xFFFFFDF8),
                ),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color(0xFFFFFDF8),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (loading) "Working…" else "Summarize and check",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (loading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Palette.Green2,
                    trackColor = Palette.Line,
                )
                Spacer(Modifier.height(6.dp))
                Text(progressText, fontSize = 12.sp, color = Palette.Muted)
                Text(
                    "The first run loads the models. This can take a few minutes.",
                    fontSize = 12.sp,
                    color = Palette.Muted,
                )
            }

            if (status != null && !loading) {
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 13.sp, color = Palette.Muted)
            }
        }

        item {
            Text(
                "Your text is sent to this server for analysis. Saved results stay in this device's history until you delete them.",
                fontSize = 11.sp,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
internal fun fieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Green2,
    unfocusedBorderColor = Palette.Line,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color(0xFFFBF8F0),
    cursorColor = Palette.Green2,
    focusedTextColor = Palette.Ink,
    unfocusedTextColor = Palette.Ink,
)

/* ---------------- Answer ---------------- */

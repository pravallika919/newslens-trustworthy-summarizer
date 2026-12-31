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
internal fun HistoryScreen(
    server: String,
    clientId: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<HistoryItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    androidx.compose.runtime.LaunchedEffect(reload, server) {
        error = null
        try {
            items = withContext(Dispatchers.IO) { Api.history(server, clientId) }
        } catch (e: Exception) {
            error = e.message ?: "Could not load history."
            items = emptyList()
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("History", style = MaterialTheme.typography.headlineLarge, color = Palette.Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "Saved analyses from this device. No name or email is stored.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        if (error != null) {
            item {
                Surface(color = Palette.RedBg, shape = RoundedCornerShape(9.dp)) {
                    Text(
                        error!!,
                        modifier = Modifier.padding(11.dp),
                        color = Palette.Red,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        when {
            items == null -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.Green2, strokeWidth = 2.dp)
                }
            }

            items!!.isEmpty() -> item {
                Panel {
                    Text("Nothing saved yet", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Run an analysis and it appears here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Muted,
                    )
                }
            }

            else -> items(items!!) { item ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpen(item.id) },
                        ) {
                            Text(
                                item.title.ifBlank { "Untitled analysis" },
                                fontFamily = FontFamily.Serif,
                                fontSize = 16.sp,
                                color = Palette.Ink,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "${item.sourceName.ifBlank { "Pasted text" }} · ${formatDate(item.createdAt)} · ${item.claimCount} claims",
                                fontSize = 11.sp,
                                color = Palette.Muted,
                                maxLines = 2,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = when {
                                item.trustScore >= 80 -> Palette.OkBg
                                item.trustScore >= 50 -> Palette.AmberBg
                                else -> Palette.RedBg
                            },
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(
                                "${item.trustScore}/100",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    item.trustScore >= 80 -> Palette.Ok
                                    item.trustScore >= 50 -> Palette.Amber
                                    else -> Palette.Red
                                },
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        Api.deleteHistory(server, clientId, item.id)
                                    }
                                    reload += 1
                                } catch (e: Exception) {
                                    error = e.message ?: "Could not delete this summary."
                                }
                            }
                        }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete this summary",
                                tint = Palette.Muted,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- About ---------------- */

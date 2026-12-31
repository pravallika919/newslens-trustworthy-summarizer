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
internal fun AboutScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("About NewsLens", style = MaterialTheme.typography.headlineLarge, color = Palette.Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "A trustworthy news summarization system. It makes a short summary, shows the exact " +
                    "article sentences behind each summary point, and checks the article's own facts " +
                    "against independent sources.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        item {
            Panel {
                Text("What is this application?", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "NewsLens reads a PDF, DOCX or TXT article, or text that you paste. It writes a " +
                        "summary, links each summary statement to the article sentences that support or " +
                        "contradict it, and gives a summary trust score. A second, separate stage " +
                        "checks the article's own factual claims against independent outside sources " +
                        "and shows the sources it used.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }

        item {
            Panel {
                Text("Why is it important?", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "People read a lot of news in a short time. A summary helps, but it can drop an " +
                        "important fact or add one that the article never said. Readers also need to " +
                        "know whether the article itself is reliable. NewsLens shows its evidence, so " +
                        "a reader can check the writing and the facts before accepting them.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }

        item {
            Panel {
                Text("Problem addressed", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Research on news summarization shows four common problems. Summaries can contain " +
                        "claims that the article does not support. Similarity scores are often treated " +
                        "as if they prove a fact. Verification tools usually give one overall verdict " +
                        "and hide how they reached it. And repeated reports are often counted as if " +
                        "they were independent confirmation. NewsLens addresses each problem with a " +
                        "visible, step-by-step result.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }

        item {
            Panel {
                Text("Project objectives", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(6.dp))
                listOf(
                    "To generate summaries with less unsupported or missing information.",
                    "To clearly link each summary point with the relevant original source sentence.",
                    "To check the correctness of the summary using the source sentences and provide a trust score.",
                ).forEachIndexed { index, line ->
                    Row(modifier = Modifier.padding(bottom = 6.dp)) {
                        Text("${index + 1}.  ", fontSize = 14.sp, color = Palette.Green2, fontWeight = FontWeight.Bold)
                        Text(line, fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFF34423C))
                    }
                }
            }
        }

        item {
            Panel {
                Text("Key features", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(6.dp))
                listOf(
                    "AI-powered news summarization",
                    "Claim-level summary verification",
                    "Original source sentence evidence",
                    "Summary trust scoring",
                    "Independent news fact verification",
                    "External evidence retrieval",
                    "Source credibility and independence assessment",
                    "Transparent verification results",
                    "Article uploads and pasted text",
                ).forEach { line ->
                    Row(modifier = Modifier.padding(bottom = 4.dp)) {
                        Text("•  ", color = Palette.Green2, fontSize = 13.sp)
                        Text(line, fontSize = 13.sp, color = Color(0xFF34423C))
                    }
                }
            }
        }

        item {
            Panel {
                Text("User benefits", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "You can read the important points of a long article in seconds. You can find the " +
                        "exact sentence behind each point, see which points the article does not " +
                        "support, and see whether independent sources agree, disagree, or do not " +
                        "cover the article. That helps you decide what to trust and what to check further.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }

        item {
            Panel {
                Text("What the results do not mean", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "A high summary trust score means the summary is faithful to your article. It does " +
                        "not mean the article is true. A verified claim means independent sources agree " +
                        "with it, not that it is beyond doubt. A claim with insufficient evidence is " +
                        "not false. An article is never called true or false as a whole.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }

        item {
            Panel {
                Text("Technology and methodology", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Summary stage: BART writes the summary. A long article is summarized in parts " +
                        "and the parts are summarized again. SBERT finds the closest article sentences, " +
                        "near-duplicates are removed, and an NLI model labels each pair supported, " +
                        "contradicted or neutral. Only real article sentences are shown as evidence.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "score = 70 × supported share\n+ 30 × evidence share\n− 15 per contradicted claim\nclamped to 0–100",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Palette.Green,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF2ECDF), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Fact stage: factual claims are taken from the article in their own words. Each " +
                        "claim is searched on DuckDuckGo, Google News and Wikipedia (Tavily or Brave " +
                        "when a key is set). Duplicate and syndicated reports are grouped and counted " +
                        "once. The server reads the pages, keeps the sentences close to the claim, and " +
                        "compares them with the claim using the NLI model. The four results are " +
                        "Verified, Contradicted, Conflicting Reports and Insufficient Evidence.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Known limits: the NLI model is small and can read a correct sentence as neutral. " +
                        "Some pages cannot be read, and the app says so. Credibility labels come from a " +
                        "short project list. The summary trust score is a project formula. No tool can " +
                        "prove that a claim is true.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
            }
        }

        item {
            Text(
                "NewsLens AI · GITAM University capstone project\nS. Pravallika · P. Nishanth · V. Sampath · Guide: Mr. Gunti Spandan",
                fontSize = 11.sp,
                color = Palette.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
    }
}

/* ---------------- Small parts ---------------- */

@Composable
internal fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        color = Palette.Panel,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.Line, RoundedCornerShape(12.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
internal fun SectionHead(title: String, tag: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
        Text(tag, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Palette.Muted, letterSpacing = 0.6.sp)
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.Muted, letterSpacing = 1.sp)
}

@Composable
internal fun ServerDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(current) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Panel,
        title = { Text("Server address", fontFamily = FontFamily.Serif, color = Palette.Ink) },
        text = {
            Column {
                Text(
                    "The app sends each article to this server. Enter the public address of a NewsLens backend. A chat preview link does not work on a phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors(),
                )
                if (testResult != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(testResult!!, fontSize = 12.sp, color = Palette.Muted)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        testing = true
                        testResult = try {
                            withContext(Dispatchers.IO) { Api.health(value) }
                            "The server answered. NewsLens is ready."
                        } catch (e: Exception) {
                            "No connection. ${e.message}"
                        } finally {
                            testing = false
                        }
                    }
                },
                enabled = !testing,
            ) {
                Text(if (testing) "Testing…" else "Test", color = Palette.Green2)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel", color = Palette.Muted) }
                TextButton(onClick = { onSave(value) }) { Text("Save", color = Palette.Green2) }
            }
        },
    )
}

/* ---------------- Helpers ---------------- */

internal fun queryName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    } catch (e: Exception) {
        null
    }
}

internal fun formatDate(seconds: Long): String {
    if (seconds <= 0L) return ""
    val format = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
    return format.format(Date(seconds * 1000))
}

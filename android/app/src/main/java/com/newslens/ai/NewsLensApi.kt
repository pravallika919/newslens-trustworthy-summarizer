package com.newslens.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/* ---------- Result types (match the server JSON) ---------- */

data class Sentence(val id: String, val text: String)

data class Evidence(
    val sentenceId: String,
    val text: String,
    val similarity: Double,
    val confidence: Double,
)

data class Claim(
    val id: String,
    val text: String,
    val verdict: String,
    val evidence: List<Evidence>,
    val contradicted: List<Evidence>,
)

data class Trust(val score: Int, val reasons: List<String>)

data class MissingFact(
    val sentenceId: String,
    val text: String,
    val facts: List<String>,
)

data class Credibility(val label: String, val score: Double, val reason: String)

data class FactSource(
    val sourceId: String,
    val title: String,
    val url: String,
    val publisher: String,
    val publishedAt: String?,
    val excerpt: String,
    val relation: String,
    val confidence: Double,
    val credibility: Credibility,
)

data class FactDuplicate(val title: String, val url: String, val publisher: String, val reason: String)

data class ArticleClaim(
    val id: String,
    val sentenceId: String,
    val text: String,
    val checkText: String,
    val status: String,
    val statusLabel: String,
    val reason: String,
    val independentSources: Int,
    val sourcesChecked: Int,
    val evidence: List<FactSource>,
    val duplicates: List<FactDuplicate>,
)

data class FactCheck(
    val available: Boolean,
    val message: String,
    val providers: List<String>,
    val evidenceSources: Int,
    val claims: List<ArticleClaim>,
    val verified: Int,
    val contradicted: Int,
    val insufficient: Int,
    val conflicting: Int,
    val total: Int,
    val corroboration: Int?,
    val method: String,
    val errors: List<String>,
)

data class Analysis(
    val id: String?,
    val sourceName: String,
    val summary: String,
    val claims: List<Claim>,
    val trust: Trust,
    val missing: List<MissingFact>,
    val sentenceCount: Int,
    val articleReadingTime: String,
    val summaryReadingTime: String,
    val generatedAt: Long,
    val processingNote: String = "",
    val factCheck: FactCheck? = null,
)

data class HistoryItem(
    val id: String,
    val createdAt: Long,
    val sourceName: String,
    val title: String,
    val trustScore: Int,
    val claimCount: Int,
)

data class ExtractedDocument(
    val filename: String,
    val kind: String,
    val pages: Int,
    val words: Int,
    val text: String,
)

class ApiException(message: String) : Exception(message)

/* ---------- HTTP client ---------- */

object Api {

    private const val READ_TIMEOUT_MS = 300_000

    private fun open(url: String, method: String): HttpURLConnection {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw ApiException(
                "No server address is set. Tap the gear icon and enter the address of your NewsLens server."
            )
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 20_000
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("Accept", "application/json")
        return connection
    }

    private fun readBody(stream: InputStream?): String =
        stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""

    private fun fail(connection: HttpURLConnection): Nothing {
        val code = connection.responseCode
        val body = readBody(connection.errorStream)
        val detail = try {
            JSONObject(body).optString("detail", "")
        } catch (e: Exception) {
            ""
        }
        val message = when {
            code == 401 || code == 403 ->
                "The server blocked the request (HTTP $code). " +
                    "A chat preview link works only in its owner's browser, not on a phone. " +
                    "Tap the gear icon, enter the address of a public NewsLens server, and tap Test."
            code == 404 ->
                "The server has no NewsLens API at this address (HTTP 404). " +
                    "Check the address in the gear icon settings."
            code in 500..599 ->
                "The server had a problem (HTTP $code). Try again in a moment."
            detail.isNotBlank() -> detail
            else -> "The server said no (HTTP $code)."
        }
        throw ApiException(message)
    }

    private fun base(server: String): String = server.trim().trimEnd('/')

    fun health(server: String): Boolean {
        val connection = open(base(server) + "/api/health", "GET")
        try {
            if (connection.responseCode !in 200..299) fail(connection)
            return true
        } finally {
            connection.disconnect()
        }
    }

    fun analyze(server: String, article: String, sourceName: String, clientId: String): Analysis {
        val body = JSONObject()
            .put("article", article)
            .put("source_name", sourceName)
            .put("client_id", clientId)
            .put("save", true)
            .toString()

        val connection = open(base(server) + "/api/analyze", "POST")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) fail(connection)
            return parseAnalysis(JSONObject(readBody(connection.inputStream)))
        } finally {
            connection.disconnect()
        }
    }

    fun extract(
        server: String,
        filename: String,
        mimeType: String,
        bytes: ByteArray,
    ): ExtractedDocument {
        val boundary = "----NewsLens" + UUID.randomUUID().toString().replace("-", "")
        val safeName = filename.replace("\"", "").replace("\r", "").replace("\n", "")

        val head = buildString {
            append("--$boundary\r\n")
            append("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
            append("Content-Type: ${mimeType.ifBlank { "application/octet-stream" }}\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

        val connection = open(base(server) + "/api/extract", "POST")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.setFixedLengthStreamingMode(head.size + bytes.size + tail.size)
            connection.outputStream.use { out ->
                out.write(head)
                out.write(bytes)
                out.write(tail)
            }
            if (connection.responseCode !in 200..299) fail(connection)
            val json = JSONObject(readBody(connection.inputStream))
            return ExtractedDocument(
                filename = json.optString("filename", filename),
                kind = json.optString("kind", "txt"),
                pages = json.optInt("pages", 0),
                words = json.optInt("words", 0),
                text = json.optString("text", ""),
            )
        } finally {
            connection.disconnect()
        }
    }

    fun factCheck(
        server: String,
        article: String,
        clientId: String,
        historyId: String?,
    ): FactCheck {
        val body = JSONObject()
            .put("article", article)
            .put("client_id", clientId)
            .put("history_id", historyId ?: "")
            .put("max_claims", 6)
            .toString()

        val connection = open(base(server) + "/api/factcheck", "POST")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) fail(connection)
            return parseFactCheck(JSONObject(readBody(connection.inputStream)))
        } finally {
            connection.disconnect()
        }
    }

    fun history(server: String, clientId: String): List<HistoryItem> {
        val connection = open(base(server) + "/api/history?client_id=$clientId&limit=100", "GET")
        try {
            if (connection.responseCode != 200) fail(connection)
            val array = JSONArray(readBody(connection.inputStream))
            return (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                HistoryItem(
                    id = item.getString("id"),
                    createdAt = item.optLong("created_at"),
                    sourceName = item.optString("source_name"),
                    title = item.optString("title"),
                    trustScore = item.optInt("trust_score"),
                    claimCount = item.optInt("claim_count"),
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    fun historyItem(server: String, clientId: String, id: String): Analysis {
        val connection = open(base(server) + "/api/history/$id?client_id=$clientId", "GET")
        try {
            if (connection.responseCode != 200) fail(connection)
            return parseAnalysis(JSONObject(readBody(connection.inputStream)))
        } finally {
            connection.disconnect()
        }
    }

    fun deleteHistory(server: String, clientId: String, id: String) {
        val connection = open(base(server) + "/api/history/$id?client_id=$clientId", "DELETE")
        try {
            if (connection.responseCode !in 200..299) fail(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseEvidence(array: JSONArray): List<Evidence> =
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            Evidence(
                sentenceId = item.optString("sentence_id"),
                text = item.optString("text"),
                similarity = item.optDouble("similarity", 0.0),
                confidence = item.optDouble("nli_confidence", 0.0),
            )
        }

    private fun parseAnalysis(json: JSONObject): Analysis {
        val claimsJson = json.optJSONArray("claims") ?: JSONArray()
        val claims = (0 until claimsJson.length()).map { index ->
            val item = claimsJson.getJSONObject(index)
            Claim(
                id = item.optString("id"),
                text = item.optString("text"),
                verdict = item.optString("verdict", "unsupported"),
                evidence = parseEvidence(item.optJSONArray("evidence") ?: JSONArray()),
                contradicted = parseEvidence(item.optJSONArray("contradicted") ?: JSONArray()),
            )
        }

        val trustJson = json.optJSONObject("trust") ?: JSONObject()
        val reasonsJson = trustJson.optJSONArray("reasons") ?: JSONArray()
        val reasons = (0 until reasonsJson.length()).map { reasonsJson.optString(it) }

        val missingJson = json.optJSONArray("missing_info") ?: JSONArray()
        val missing = (0 until missingJson.length()).map { index ->
            val item = missingJson.getJSONObject(index)
            val factsJson = item.optJSONArray("facts") ?: JSONArray()
            MissingFact(
                sentenceId = item.optString("sentence_id"),
                text = item.optString("text"),
                facts = (0 until factsJson.length()).map { factsJson.optString(it) },
            )
        }

        val timeJson = json.optJSONObject("reading_time") ?: JSONObject()
        val processing = json.optJSONObject("processing")
        val savedFact = json.optJSONObject("fact_check")
        return Analysis(
            id = if (json.isNull("id")) null else json.optString("id"),
            sourceName = json.optString("source_name", "Pasted text"),
            summary = json.optString("summary"),
            claims = claims,
            trust = Trust(trustJson.optInt("score", 0), reasons),
            missing = missing,
            sentenceCount = (json.optJSONArray("sentences") ?: JSONArray()).length(),
            articleReadingTime = timeJson.optJSONObject("article")?.optString("label") ?: "",
            summaryReadingTime = timeJson.optJSONObject("summary")?.optString("label") ?: "",
            generatedAt = json.optLong("generated_at", 0L),
            processingNote = processing?.optString("note") ?: "",
            factCheck = savedFact?.let { parseFactCheck(it) },
        )
    }

    private fun parseFactCheck(json: JSONObject): FactCheck {
        val claimsJson = json.optJSONArray("claims") ?: JSONArray()
        val claims = (0 until claimsJson.length()).map { index ->
            val item = claimsJson.getJSONObject(index)
            val evidenceJson = item.optJSONArray("evidence") ?: JSONArray()
            val evidence = (0 until evidenceJson.length()).map { position ->
                val row = evidenceJson.getJSONObject(position)
                val credit = row.optJSONObject("credibility") ?: JSONObject()
                FactSource(
                    sourceId = row.optString("source_id"),
                    title = row.optString("title"),
                    url = row.optString("url"),
                    publisher = row.optString("publisher"),
                    publishedAt = if (row.isNull("published_at")) null else row.optString("published_at"),
                    excerpt = row.optString("excerpt"),
                    relation = row.optString("relation", "neutral"),
                    confidence = row.optDouble("confidence", 0.0),
                    credibility = Credibility(
                        label = credit.optString("label", "Unknown"),
                        score = credit.optDouble("score", 0.0),
                        reason = credit.optString("reason", ""),
                    ),
                )
            }
            val dupJson = item.optJSONArray("duplicates") ?: JSONArray()
            val duplicates = (0 until dupJson.length()).map { position ->
                val row = dupJson.getJSONObject(position)
                FactDuplicate(
                    title = row.optString("title"),
                    url = row.optString("url"),
                    publisher = row.optString("publisher"),
                    reason = row.optString("reason"),
                )
            }
            ArticleClaim(
                id = item.optString("id"),
                sentenceId = item.optString("sentence_id"),
                text = item.optString("text"),
                checkText = item.optString("check_text"),
                status = item.optString("status", "insufficient"),
                statusLabel = item.optString("status_label", "Insufficient Evidence"),
                reason = item.optString("reason"),
                independentSources = item.optInt("independent_source_count", 0),
                sourcesChecked = item.optInt("sources_checked", 0),
                evidence = evidence,
                duplicates = duplicates,
            )
        }

        val summary = json.optJSONObject("summary") ?: JSONObject()
        val search = json.optJSONObject("search") ?: JSONObject()
        val providersJson = search.optJSONArray("providers") ?: JSONArray()
        val errorsJson = search.optJSONArray("errors") ?: JSONArray()
        val corroboration = json.optJSONObject("corroboration")

        return FactCheck(
            available = json.optBoolean("available", false),
            message = json.optString("message"),
            providers = (0 until providersJson.length()).map { providersJson.optString(it) },
            evidenceSources = search.optInt("evidence_sources", 0),
            claims = claims,
            verified = summary.optInt("verified", 0),
            contradicted = summary.optInt("contradicted", 0),
            insufficient = summary.optInt("insufficient", 0),
            conflicting = summary.optInt("conflicting", 0),
            total = summary.optInt("total", claims.size),
            corroboration = if (corroboration == null || corroboration.isNull("percent")) null
                else corroboration.optInt("percent"),
            method = json.optString("method"),
            errors = (0 until errorsJson.length()).map { errorsJson.optString(it) },
        )
    }
}

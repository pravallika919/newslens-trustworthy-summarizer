package com.newslens.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/* ---------- Result types (match the server JSON) ---------- */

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
        val body = readBody(connection.errorStream)
        val message = try {
            JSONObject(body).optString("detail", "Server error ${connection.responseCode}")
        } catch (e: Exception) {
            "Server error ${connection.responseCode}"
        }
        throw ApiException(message)
    }

    private fun base(server: String): String = server.trim().trimEnd('/')

    fun health(server: String): Boolean {
        val connection = open(base(server) + "/api/health", "GET")
        return try {
            connection.responseCode == 200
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
        )
    }
}

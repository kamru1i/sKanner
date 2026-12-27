package me.kamrulislam.skanner.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Direct zero-server Google Drive REST API v3 multipart uploader (`drive.file` scope).
 * Stores scanned PDFs in the user's own free 15 GB Google Drive under `/sKanner Backups/`.
 */
object GoogleDriveRestBackupClient {

    private const val FOLDER_NAME = "sKanner Backups"
    private val ID_REGEX = Regex(""""id"\s*:\s*"([^"]+)"""")

    suspend fun uploadPdf(
        accessToken: String,
        pdfFile: File,
        displayName: String,
        cachedFolderId: String?,
        onFolderResolved: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = accessToken.trim()
            require(token.isNotEmpty()) { "Google Drive access token is empty." }

            val folderId = cachedFolderId?.takeIf { it.isNotBlank() }
                ?: findOrCreateFolder(token).also(onFolderResolved)

            val fileName = if (displayName.endsWith(".pdf", true)) displayName else "$displayName.pdf"
            val boundary = "skanner_${System.currentTimeMillis()}"
            val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            }

            try {
                val metadata = """{"name":"${escapeJson(fileName)}","parents":["$folderId"]}"""
                DataOutputStream(conn.outputStream).use { out ->
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    out.write(metadata.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n--$boundary\r\n")
                    out.writeBytes("Content-Type: application/pdf\r\n\r\n")
                    FileInputStream(pdfFile).use { input ->
                        input.copyTo(out)
                    }
                    out.writeBytes("\r\n--$boundary--\r\n")
                    out.flush()
                }
                val code = conn.responseCode
                val body = readBody(conn, code in 200..299)
                if (code !in 200..299) {
                    error("Drive upload failed (HTTP $code): ${body.take(180)}")
                }
                ID_REGEX.find(body)?.groupValues?.get(1) ?: "uploaded"
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun findOrCreateFolder(token: String): String {
        val query = java.net.URLEncoder.encode(
            "name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false",
            "UTF-8",
        )
        val searchUrl = URL("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)&pageSize=1")
        val searchConn = (searchUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = searchConn.responseCode
            val body = readBody(searchConn, code in 200..299)
            if (code in 200..299) {
                val existing = ID_REGEX.find(body)?.groupValues?.get(1)
                if (!existing.isNullOrBlank()) return existing
            }
        } finally {
            searchConn.disconnect()
        }

        // Create folder
        val createUrl = URL("https://www.googleapis.com/drive/v3/files")
        val createConn = (createUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            val payload = """{"name":"$FOLDER_NAME","mimeType":"application/vnd.google-apps.folder"}"""
            createConn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = createConn.responseCode
            val body = readBody(createConn, code in 200..299)
            if (code !in 200..299) error("Could not create Drive folder (HTTP $code): ${body.take(160)}")
            return ID_REGEX.find(body)?.groupValues?.get(1) ?: error("No folder id returned by Drive API")
        } finally {
            createConn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, ok: Boolean): String {
        val stream = (if (ok) conn.inputStream else conn.errorStream) ?: return ""
        return BufferedReader(InputStreamReader(stream)).use { it.readText() }
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")
}

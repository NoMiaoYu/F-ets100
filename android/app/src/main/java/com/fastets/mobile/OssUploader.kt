package com.fastets.mobile

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

class OssConfig(raw: JSONObject) {
    private val upload = raw.optJSONObject("upload") ?: JSONObject()
    val accessKeyId: String = upload.optString("accessKeyId")
    val accessKeySecret: String = upload.optString("accessKeySecret")
    val securityToken: String = upload.optString("securityToken")
    val bucket: String = upload.optString("bucket")
    val endpoint: String = upload.optString("endpoint")
    val cname: String = upload.optString("cname")
    val mp3Path: String = raw.optString("mp3Path")
    val spxPath: String = raw.optString("spxPath")
    val xmlPath: String = raw.optString("xmlPath")

    fun validate() {
        if (accessKeyId.isEmpty() || accessKeySecret.isEmpty() ||
            securityToken.isEmpty() || bucket.isEmpty() || endpoint.isEmpty()
        ) {
            throw EtsException("OSS 配置不完整")
        }
    }
}

data class OssObject(val key: String, val url: String)

class OssUploader(
    private val config: OssConfig,
    private val http: OkHttpClient = defaultClient()
) {
    suspend fun upload(bytes: ByteArray, kind: String, extension: String): OssObject =
        withContext(Dispatchers.IO) {
            config.validate()
            val prefix = when (kind) {
                "xml" -> config.xmlPath
                "speex" -> config.spxPath
                else -> config.mp3Path
            }
            val key = prefix + "public_" + randomHex(32).lowercase() + "_" +
                System.currentTimeMillis() + extension
            val md5 = Base64.encodeToString(
                MessageDigest.getInstance("MD5").digest(bytes),
                Base64.NO_WRAP
            )
            val date = gmtDate()
            val canonicalHeaders =
                "x-oss-object-acl:public-read\n" +
                    "x-oss-security-token:${config.securityToken}\n"
            val stringToSign = "PUT\n$md5\napplication/octet-stream\n$date\n" +
                "$canonicalHeaders/${config.bucket}/$key"
            val signature = Base64.encodeToString(
                hmacSha1(config.accessKeySecret, stringToSign),
                Base64.NO_WRAP
            )
            val url = "https://${config.bucket}.${config.endpoint}/$key"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "OSS ${config.accessKeyId}:$signature")
                .header("x-oss-object-acl", "public-read")
                .header("x-oss-security-token", config.securityToken)
                .header("Date", date)
                .header("Content-MD5", md5)
                .header("Content-Type", "application/octet-stream")
                .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val text = response.body?.string().orEmpty().take(300)
                    throw EtsException("OSS 上传失败 HTTP ${response.code}: $text")
                }
            }
            OssObject(key, publicUrl(key))
        }

    private fun publicUrl(key: String): String {
        if (config.cname.isNotEmpty()) {
            return "${config.cname.trimEnd('/')}/$key"
        }
        return "https://${config.bucket}.${config.endpoint}/$key"
    }

    private fun hmacSha1(secret: String, text: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return mac.doFinal(text.toByteArray(Charsets.UTF_8))
    }

    private fun gmtDate(): String {
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("GMT")
        return format.format(Date())
    }

    private fun randomHex(length: Int): String {
        val chars = "0123456789abcdef"
        return (1..length).map { chars[Random.nextInt(16)] }.joinToString("")
    }

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}

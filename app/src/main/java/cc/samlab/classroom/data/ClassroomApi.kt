package cc.samlab.classroom.data

import android.content.Context
import cc.samlab.classroom.R
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ClassroomUser(
    val id: Long,
    val username: String,
    val avatar: String?,
    val role: String,
    val name: String?,
    val studentNumber: String?,
    val className: String?,
    val access: Access = Access.legacy,
    val managedIds: List<Long> = emptyList(),
)

class ApiException(val status: Int, message: String, val code: String? = null) : IOException(message)

class ClassroomApi(private val context: Context, private val server: String) {
    private val cookies = SessionCookies(context, server)
    private val mutex = Mutex()

    suspend fun currentUser(): ClassroomUser? = try {
        user(request("/auth/me"))
    } catch (error: ApiException) {
        if (error.status != 401) throw error
        cookies.clear()
        null
    }

    suspend fun courseSchedule(): CourseSchedule = CourseSchedule.parse(request("/schedule"))

    suspend fun teachingTasks() = request("/attendance-tasks").getJSONArray("items")

    suspend fun openAttendance(classId: Long, minutes: Int, lateMinutes: Int) {
        require(classId > 0 && minutes in 1..180 && lateMinutes in 0..minutes)
        val now = java.time.Instant.now()
        request("/attendance-tasks", JSONObject().apply {
            put("teaching_class_id", classId)
            put("start_at", now.toString())
            put("late_at", now.plusSeconds(lateMinutes * 60L).toString())
            put("end_at", now.plusSeconds(minutes * 60L).toString())
        }, expectedStatus = 201)
    }

    suspend fun closeAttendance(taskId: Long) {
        request("/attendance-tasks/$taskId/end", JSONObject())
    }

    suspend fun catalogue() = request("/courses").getJSONArray("items")

    suspend fun work() = request("/access/work").getJSONArray("items")

    suspend fun runAction(id: Long) = request("/access/run/$id", JSONObject())

    suspend fun captcha(): String = request("/captcha").getString("image")

    suspend fun faceStatus(): JSONObject = request("/faces/me")

    suspend fun faceConsent(agree: Boolean) {
        request("/faces/consent", JSONObject().put("decision", if (agree) "agree" else "withdraw")
            .put("policy_version", "face-v1"))
    }

    suspend fun attendanceTasks(): org.json.JSONArray = request("/attendance-tasks/available")
        .optJSONArray("items") ?: throw IOException(context.getString(R.string.invalid_server_response))

    suspend fun attendanceHistory(): org.json.JSONArray = request("/attendance/me")
        .optJSONArray("items") ?: throw IOException(context.getString(R.string.invalid_server_response))

    suspend fun registerPushToken(token: String) {
        request("/android/push-token", JSONObject().put("token", token))
    }

    suspend fun checkIn(taskId: Long, jpeg: ByteArray): JSONObject {
        require(taskId > 0 && jpeg.isNotEmpty() && jpeg.size <= MAX_AVATAR_BYTES)
        val boundary = "Classroom-${java.util.UUID.randomUUID()}"
        val header = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"capture.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
        val payload = header.toByteArray() + jpeg + "\r\n--$boundary--\r\n".toByteArray()
        return request("/attendance-tasks/$taskId/check-in", raw = payload,
            contentType = "multipart/form-data; boundary=$boundary",
            acceptResponse = { status, body -> validCheckInResponse(status, body.optString("status")) })
    }

    suspend fun avatarRequests(): org.json.JSONArray = request("/requests").optJSONArray("items")
        ?: throw IOException(context.getString(R.string.invalid_server_response))

    suspend fun uploadAvatar(bytes: ByteArray, consent: Boolean): Long {
        val upload = AvatarUpload(bytes, consent)
        val result = request("/avatar-requests", raw = upload.body,
            contentType = upload.contentType, expectedStatus = 202)
        return result.optLong("requestId", -1).takeIf { it > 0 }
            ?: throw IOException(context.getString(R.string.invalid_server_response))
    }

    suspend fun login(username: String, password: String, code: String): ClassroomUser =
        user(request("/android/auth/login", JSONObject().apply {
            put("username", username.trim())
            put("password", password)
            put("code", code.trim())
        }))

    suspend fun logout() {
        request("/auth/logout", JSONObject())
        cookies.clear()
    }

    private suspend fun user(result: JSONObject): ClassroomUser {
        val data = result.getJSONObject("user")
        val profile = request("/profile").optJSONObject("profile")
        val grants = data.optJSONObject("access")
        val access = if (!data.has("access")) Access.legacy else {
            val codes = grants?.optJSONArray("codes")
            val roles = grants?.optJSONArray("roles")
            Access(
                codes = List(codes?.length() ?: 0) { codes!!.optString(it) }.toSet(),
                roleNames = List(roles?.length() ?: 0) { roles!!.getJSONObject(it).getString("name") },
            )
        }
        return ClassroomUser(
            access = access,
            managedIds = grants?.optJSONArray("classIds")?.let { ids -> List(ids.length()) { ids.getLong(it) } }.orEmpty(),
            id = data.getLong("id"),
            role = data.getString("role"),
            name = profile?.optString("name")?.takeIf { it.isNotBlank() },
            studentNumber = profile?.optString("student_no")?.takeIf { it.isNotBlank() },
            className = profile?.optString("class_name")?.takeIf { it.isNotBlank() },
            username = data.getString("username"),
            avatar = data.optString("avatar").takeUnless { it.isEmpty() || it == "null" },
        )
    }

    private suspend fun request(path: String, body: JSONObject? = null, raw: ByteArray? = null,
        contentType: String? = null, expectedStatus: Int? = null,
        acceptResponse: ((Int, JSONObject) -> Boolean)? = null): JSONObject =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val uri = URI("$server/api$path")
                val connection = uri.toURL().openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 10_000
                    connection.readTimeout = if (raw != null) 60_000 else 15_000
                    connection.instanceFollowRedirects = false
                    connection.requestMethod = if (body == null && raw == null) "GET" else "POST"
                    connection.setRequestProperty("Accept", "application/json")
                    cookies.headers(uri).forEach { (name, values) ->
                        connection.setRequestProperty(name, values.joinToString("; "))
                    }
                    if (body != null || raw != null) {
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", contentType ?: "application/json; charset=utf-8")
                        connection.outputStream.use { it.write(raw ?: body.toString().toByteArray(Charsets.UTF_8)) }
                    }
                    val status = connection.responseCode
                    cookies.update(uri, connection.headerFields)
                    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val result = try {
                        JSONObject(text)
                    } catch (_: Exception) {
                        throw ApiException(status, context.getString(R.string.invalid_server_response))
                    }
                    if (status !in 200..299) {
                        throw ApiException(
                            status,
                            result.optString("message").ifBlank {
                                context.getString(R.string.request_failed)
                            },
                            result.optString("code"),
                        )
                    }
                    if ((expectedStatus != null && status != expectedStatus) ||
                        acceptResponse?.invoke(status, result) == false) {
                        throw IOException(context.getString(R.string.invalid_server_response))
                    }
                    result
                } finally {
                    connection.disconnect()
                }
            }
        }
}

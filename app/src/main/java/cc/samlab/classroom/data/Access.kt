package cc.samlab.classroom.data

/** Only a legacy server omits the access field. A present, empty set means revoked. */
data class Access(val codes: Set<String>, val roleNames: List<String> = emptyList()) {
    fun can(code: String) = code in codes
    val canLaunch get() = showCourses && can("attendance:create")
    val showTeaching get() = canLaunch || can("attendance:read") || can("schedule:create") ||
        codes.any { it.startsWith("roster:") || it.startsWith("users:") } ||
        can("schedule:edit") || can("schedule:cancel") || can("schedule:reschedule")
    val showAttendance get() = can("student:available") || can("student:records")
    val showAvatar get() = can("profile:avatar") && can("requests:read")
    val showExtensions get() = can("courses:catalog") || codes.any { it.startsWith("work:link:") }
    val showCourses get() = can("schedule:read")
    val canCheckIn get() = can("student:available") && can("student:checkin") && can("profile:face")

    companion object {
        val legacy = Access(setOf("schedule:read", "student:available", "student:records",
            "student:checkin", "profile:face", "student:push", "profile:avatar", "requests:read"))
    }
}

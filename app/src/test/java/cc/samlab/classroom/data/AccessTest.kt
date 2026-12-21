package cc.samlab.classroom.data

import org.junit.Assert.*
import org.junit.Test

class AccessTest {
    @Test fun emptyGrantsNeverUseLegacyDefaults() {
        val revoked = Access(emptySet())
        assertFalse(revoked.showCourses || revoked.showAttendance || revoked.showAvatar || revoked.canCheckIn)
        assertTrue(Access.legacy.canCheckIn && Access.legacy.showCourses && Access.legacy.showAvatar)
    }
    @Test fun attendanceHistoryDoesNotPermitCapture() {
        val history = Access(setOf("student:records"))
        assertTrue(history.showAttendance)
        assertFalse(history.canCheckIn)
        assertFalse(Access(setOf("student:available","student:checkin")).canCheckIn)
        assertTrue(Access(setOf("student:available","student:checkin","profile:face")).canCheckIn)
    }

    @Test fun extensionsRequireExplicitGrants() {
        assertFalse(Access.legacy.showExtensions)
        assertTrue(Access(setOf("courses:catalog")).showExtensions)
        assertTrue(Access(setOf("work:link:123")).showExtensions)
    }

    @Test fun mixedRoleKeepsAttendanceAndTeachingIndependent() {
        val mixed = Access(setOf("student:records", "schedule:read", "attendance:create"))
        assertTrue(mixed.showAttendance && mixed.canLaunch && mixed.showTeaching)
        assertFalse(mixed.can("attendance:end"))
        assertFalse(Access(setOf("attendance:create")).canLaunch)
        assertFalse(Access.legacy.showTeaching)
        assertTrue(Access(setOf("attendance:read")).showTeaching)
    }
}

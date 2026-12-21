package cc.samlab.classroom.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cc.samlab.classroom.R
import cc.samlab.classroom.data.Access
import cc.samlab.classroom.data.ClassroomApi
import cc.samlab.classroom.data.Course
import cc.samlab.classroom.ui.components.EntryRow
import cc.samlab.classroom.ui.components.PageLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class Task(val id: Long, val title: String)

@Composable
fun TeachingScreen(api: ClassroomApi, rights: Access, address: String, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var classes by remember { mutableStateOf(emptyList<Course>()) }
    var tasks by remember { mutableStateOf(emptyList<Task>()) }
    var selected by remember { mutableStateOf<Course?>(null) }
    var end by remember { mutableStateOf<Task?>(null) }
    var duration by remember { mutableStateOf("15") }
    var late by remember { mutableStateOf("5") }
    var message by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun refresh(action: suspend () -> Unit = {}) {
        if (busy) return
        busy = true
        error = null
        message = 0
        scope.launch {
            try {
                action()
                if (rights.canLaunch) classes = api.courseSchedule().courses.filter { it.managed }
                if (rights.can("attendance:read")) {
                    val data = api.teachingTasks()
                    tasks = buildList {
                        for (index in 0 until data.length()) {
                            val item = data.getJSONObject(index)
                            if (item.getString("status") == "ended") continue
                            add(Task(item.getLong("id"), item.getString("course_name") + " / " +
                                item.getString("class_name") + " #" + item.getLong("id")))
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message; classes = emptyList(); tasks = emptyList() }
            finally { busy = false }
        }
    }
    LaunchedEffect(api, rights) { refresh() }
    PageLayout(stringResource(R.string.teaching_title), back, action = {
        TextButton(enabled = !busy, onClick = { refresh() }) { Text(stringResource(R.string.refresh)) }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (message != 0) Text(stringResource(message), color = MaterialTheme.colorScheme.primary)
            if (rights.canLaunch) {
                Text(stringResource(R.string.teaching_launch), style = MaterialTheme.typography.titleLarge)
                if (!busy && classes.isEmpty() && error == null) Text(stringResource(R.string.teaching_none))
                for (item in classes) EntryRow(item.title, R.drawable.ic_courses,
                    onClick = { if (!busy) selected = item }, subtitle = item.className + " / " + item.term)
            }
            if (rights.can("attendance:read")) {
                Text(stringResource(R.string.teaching_tasks), style = MaterialTheme.typography.titleLarge)
                if (!busy && tasks.isEmpty() && error == null) Text(stringResource(R.string.teaching_empty))
                for (task in tasks) {
                    Text(task.title)
                    if (rights.can("attendance:end")) OutlinedButton(enabled = !busy, onClick = { end = task }) {
                        Text(stringResource(R.string.teaching_end))
                    }
                }
            }
            EntryRow(stringResource(R.string.teaching_web), R.drawable.ic_courses,
                onClick = { uri.openUri(address + "/#/dashboard") }, subtitle = stringResource(R.string.teaching_more))
        }
    }
    selected?.let { course ->
        val minutes = duration.toIntOrNull() ?: 0
        val threshold = late.toIntOrNull() ?: -1
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(course.title + " / " + course.className) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(duration, { duration = it }, singleLine = true, label = { Text(stringResource(R.string.teaching_duration)) })
                    OutlinedTextField(late, { late = it }, singleLine = true, label = { Text(stringResource(R.string.teaching_late)) })
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && minutes in 1..180 && threshold in 0..minutes, onClick = {
                    selected = null
                    refresh { api.openAttendance(course.id, minutes, threshold); message = R.string.teaching_success }
                }) { Text(stringResource(R.string.teaching_launch)) }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text(stringResource(R.string.cancel)) } })
    }
    end?.let { task ->
        AlertDialog(onDismissRequest = { end = null }, title = { Text(task.title) },
            text = { Text(stringResource(R.string.teaching_end_note)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    end = null
                    refresh { api.closeAttendance(task.id); message = R.string.teaching_done }
                }) { Text(stringResource(R.string.teaching_end)) }
            },
            dismissButton = { TextButton(onClick = { end = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

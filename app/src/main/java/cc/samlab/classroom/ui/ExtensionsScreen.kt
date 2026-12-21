package cc.samlab.classroom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cc.samlab.classroom.R
import cc.samlab.classroom.data.Access
import cc.samlab.classroom.data.ClassroomApi
import cc.samlab.classroom.ui.components.EntryRow
import cc.samlab.classroom.ui.components.PageLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray

@Composable
fun ExtensionsScreen(api: ClassroomApi, grants: Access, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(JSONArray()) }
    var courses by remember { mutableStateOf(JSONArray()) }
    var error by remember { mutableStateOf<String?>(null) }
    var completed by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(api, grants) {
        try {
            items = api.work()
            if (grants.can("courses:catalog")) courses = api.catalogue()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
    }
    PageLayout(stringResource(R.string.extensions_title), back) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            completed?.let { Text(stringResource(R.string.action_complete, it.first, it.second)) }
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                val id = item.getLong("id")
                if (!grants.can("work:link:$id")) continue
                EntryRow(title = item.getString("op"), subtitle = item.getString("menu"),
                    icon = R.drawable.ic_attendance_task, onClick = {
                        if (!busy) scope.launch {
                            busy = true
                            error = null
                            completed = null
                            try {
                                val receipt = api.runAction(id)
                                completed = receipt.getString("menu") to receipt.getString("operation")
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.message }
                            finally { busy = false }
                        }
                    })
            }
            if (grants.can("courses:catalog")) {
                Text(stringResource(R.string.catalogue_title), style = MaterialTheme.typography.titleLarge)
                if (courses.length() == 0) Text(stringResource(R.string.empty_catalogue))
                for (index in 0 until courses.length()) {
                    val course = courses.getJSONObject(index)
                    Text(course.optString("course_code") + "  " + course.optString("course_name"))
                }
            }
        }
    }
}

package com.example.samsungbugrepro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ReproScreen()
                }
            }
        }
    }
}

@Composable
private fun ReproScreen() {
    val activity = LocalContext.current as MainActivity
    val scope = rememberCoroutineScope()
    var output by remember { mutableStateOf("") }

    val log: (String) -> Unit = { line ->
        android.util.Log.i(TAG, line)
        output += line + "\n"
    }

    val repro = remember { Repro(activity) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        repro.environmentInfo(log)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Samsung Health Data SDK 1.1.0 — DST aggregation crash repro",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "1) Set device timezone to Europe/Berlin (or any DST-observing zone).\n" +
                "2) Tap \"Request permissions\" and grant Steps + Activity Summary.\n" +
                "3) Tap \"Run repro\". Observe Scenario A/B/C failing with " +
                "PlatformInternalException 9003: 1001 \"End time can not be less than start time\".",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                output = ""
                scope.launch {
                    repro.environmentInfo(log)
                    repro.requestPermissions(log)
                }
            }) { Text("Request permissions") }
            Button(onClick = {
                output = ""
                scope.launch {
                    repro.environmentInfo(log)
                    repro.runScenarios(log)
                }
            }) { Text("Run repro") }
        }
        Text(
            text = output.ifEmpty { "(no output yet)" },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        )
    }
}

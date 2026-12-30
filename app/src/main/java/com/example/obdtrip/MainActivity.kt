package com.example.obdtrip

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val obd = ObdManager(applicationContext, displacementL = 2.0, fuelMult = 1.0)

        setContent {
            val state by obd.data.collectAsState()
            val scope = rememberCoroutineScope()
            val perms = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { scope.launch { obd.connect() } }

            Column(Modifier.padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.status, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            perms.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
                        } else scope.launch { obd.connect() }
                    }) { Text("Підключити") }
                    Button(onClick = { obd.disconnect() }) { Text("Стоп") }
                    OutlinedButton(onClick = { obd.resetTrip() }) { Text("Скинути") }
                }
                Text("Середня: ${"%.1f".format(state.avgL100km)} л/100 км", style = MaterialTheme.typography.headlineMedium)
                Text("Пройдено: ${"%.2f".format(state.tripDistanceKm)} км")
                Text("Витрачено: ${"%.2f".format(state.tripFuelLiters)} л")
                Text("Миттєва: ${"%.1f".format(state.instantL100km)} л/100 | ${"%.2f".format(state.instantLph)} л/год")
                Text("Швидкість: ${state.speedKmh} км/год | Обороти: ${state.rpm} rpm")
            }
        }
    }
}

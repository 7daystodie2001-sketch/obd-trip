package com.example.obdtrip

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val BgDark = Color(0xFF0B0E14)
private val CardBg = Color(0xFF151A23)
private val CardBorder = Color(0xFF252C3A)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextSecondary = Color(0xFF94A3B8)
private val AccentGreen = Color(0xFF10B981)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val AccentBlue = Color(0xFF3B82F6)
private val BtnSecondaryBg = Color(0xFF1E293B)

enum class FuelMode {
    AUTO,
    GAS,
    LPG
}

private fun FuelMode.label(): String = when (this) {
    FuelMode.AUTO -> "AUTO"
    FuelMode.GAS -> "БЕНЗ"
    FuelMode.LPG -> "ГАЗ"
}

private fun Any.readDoubleProp(vararg names: String): Double? {
    for (name in names) {
        val prop = this::class.members.firstOrNull { it.name == name } ?: continue
        val raw = runCatching { prop.call(this) }.getOrNull() ?: continue
        when (raw) {
            is Double -> return raw
            is Float -> return raw.toDouble()
            is Int -> return raw.toDouble()
        }
    }
    return null
}

private fun Any.readFuelModeProp(vararg names: String): FuelMode? {
    for (name in names) {
        val prop = this::class.members.firstOrNull { it.name == name } ?: continue
        val raw = runCatching { prop.call(this) }.getOrNull() ?: continue
        if (raw is FuelMode) return raw
        if (raw is String) {
            when (raw.uppercase()) {
                "LPG", "GAS_LPG", "ГАЗ" -> return FuelMode.LPG
                "GAS", "PETROL", "БЕНЗ", "БЕНЗИН" -> return FuelMode.GAS
            }
        }
    }
    return null
}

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

            var fuelSelection by remember { mutableStateOf(FuelMode.AUTO) }
            var manualOverride by remember { mutableStateOf<FuelMode?>(null) }

            // 1. Прямий сигнал з ObdManager (якщо додаси)
            val directFuel: FuelMode? = remember(state) {
                state.readFuelModeProp("detectedFuel", "activeFuel", "fuelType")
            }

            // 2. Запасний евристичний детектор по корекціях (дуже приблизно, для підказки)
            val trimSum: Double? = remember(state) {
                val stft = state.readDoubleProp("stft", "shortTermFuelTrim", "fuelTrimShort")
                val ltft = state.readDoubleProp("ltft", "longTermFuelTrim", "fuelTrimLong")
                if (stft != null || ltft != null) (stft ?: 0.0) + (ltft ?: 0.0) else null
            }

            val autoDetection = remember(directFuel, trimSum) {
                when {
                    directFuel != null -> Triple(directFuel, "ECU/PID", true)
                    trimSum != null && trimSum > 8.0 -> Triple(FuelMode.LPG, "корекції > +8%", false)
                    trimSum != null && trimSum < -8.0 -> Triple(FuelMode.GAS, "корекції < -8%", false)
                    else -> Triple(FuelMode.GAS, "немає сигналу ГБО", false)
                }
            }

            LaunchedEffect(directFuel, fuelSelection) {
                if (fuelSelection == FuelMode.AUTO && directFuel != null) {
                    manualOverride = null
                }
            }

            val activeFuel: FuelMode = when {
                manualOverride != null -> manualOverride!!
                fuelSelection == FuelMode.AUTO -> autoDetection.first
                else -> fuelSelection
            }

            val fuelFactor = if (activeFuel == FuelMode.LPG) 1.15 else 1.0
            val avgDisplay = state.avgL100km * fuelFactor
            val tripFuelDisplay = state.tripFuelLiters * fuelFactor
            val instantL100Display = state.instantL100km * fuelFactor
            val instantLphDisplay = state.instantLph * fuelFactor

            val isConnected = state.status.contains("Підключено", ignoreCase = true) ||
                state.status.contains("Connected", ignoreCase = true) ||
                state.status.contains("OK", ignoreCase = true)

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = BgDark
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Верхній рядок: статус OBD + режим
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val badgeColor = if (isConnected) AccentGreen else AccentRed
                            Surface(
                                color = badgeColor.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(badgeColor)
                                    )
                                    Spacer(modifier = Modifier.width(7.dp))
                                    Text(
                                        text = state.status,
                                        color = badgeColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                }
                            }

                            val fuelColor = if (activeFuel == FuelMode.LPG) AccentAmber else AccentBlue
                            Surface(
                                color = fuelColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, fuelColor.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = if (fuelSelection == FuelMode.AUTO) "АВТО" else "РУЧНИЙ",
                                    color = fuelColor,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.SansSerif,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Чіткий індикатор: НА ЧОМУ ЗАРАЗ ЇДЕШ
                        val activeFuelColor = if (activeFuel == FuelMode.LPG) AccentAmber else AccentBlue
                        val bannerTitle = when {
                            fuelSelection == FuelMode.AUTO && autoDetection.third ->
                                "ЇДЕШ НА ${activeFuel.label()} (АВТО)"
                            fuelSelection == FuelMode.AUTO ->
                                "ЇДЕШ НА ${activeFuel.label()} (ФОН / АВТО)"
                            else ->
                                "ЇДЕШ НА ${activeFuel.label()} (РУЧНИЙ)"
                        }
                        val bannerSub = if (fuelSelection == FuelMode.AUTO) {
                            "Джерело: ${autoDetection.second}"
                        } else {
                            "Авто-перемикання вимкнене"
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = activeFuelColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, activeFuelColor.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = bannerTitle,
                                        color = activeFuelColor,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                    Text(
                                        text = bannerSub,
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                }
                                Text(
                                    text = if (activeFuel == FuelMode.LPG) "×1.15" else "×1.00",
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.SansSerif
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Перемикач AUTO / БЕНЗ / ГАЗ
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(FuelMode.AUTO, FuelMode.GAS, FuelMode.LPG).forEach { mode ->
                                val selected = fuelSelection == mode
                                val activeTint = when (mode) {
                                    FuelMode.AUTO -> AccentGreen
                                    FuelMode.GAS -> AccentBlue
                                    FuelMode.LPG -> AccentAmber
                                }
                                Button(
                                    onClick = {
                                        fuelSelection = mode
                                        manualOverride = if (mode == FuelMode.AUTO) null else mode
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) activeTint else CardBg,
                                        contentColor = if (selected) Color(0xFF0B0E14) else TextPrimary
                                    ),
                                    border = BorderStroke(1.dp, if (selected) activeTint else CardBorder)
                                ) {
                                    Text(
                                        text = mode.label(),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Головна картка: Середня витрата
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = CardBg,
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.dp, CardBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 26.dp, horizontal = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "СЕРЕДНЯ ВИТРАТА",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp,
                                    fontFamily = FontFamily.SansSerif
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = "%.1f".format(avgDisplay),
                                        color = TextPrimary,
                                        fontSize = 68.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.SansSerif
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "л/100 км",
                                        color = TextSecondary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.SansSerif,
                                        modifier = Modifier.padding(bottom = 12.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MetricCard(
                                modifier = Modifier.weight(1f),
                                label = "ПРОЙДЕНО",
                                value = "%.2f".format(state.tripDistanceKm),
                                unit = "км"
                            )
                            MetricCard(
                                modifier = Modifier.weight(1f),
                                label = "ВИТРАЧЕНО",
                                value = "%.2f".format(tripFuelDisplay),
                                unit = "л"
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MetricCard(
                                modifier = Modifier.weight(1f),
                                label = "МИТТЄВА",
                                value = "%.1f".format(instantL100Display),
                                unit = "л/100",
                                subValue = "${"%.2f".format(instantLphDisplay)} л/год"
                            )
                            MetricCard(
                                modifier = Modifier.weight(1f),
                                label = "ШВИДКІСТЬ",
                                value = "${state.speedKmh}",
                                unit = "км/год",
                                subValue = "${state.rpm} rpm"
                            )
                        }
                    }

                    // Кнопки керування
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    perms.launch(
                                        arrayOf(
                                            Manifest.permission.BLUETOOTH_CONNECT,
                                            Manifest.permission.BLUETOOTH_SCAN
                                        )
                                    )
                                } else {
                                    scope.launch { obd.connect() }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
                        ) {
                            Text(
                                text = "Підключити",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.SansSerif
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { obd.disconnect() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = BtnSecondaryBg),
                                border = BorderStroke(1.dp, CardBorder)
                            ) {
                                Text(
                                    text = "Стоп",
                                    color = TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.SansSerif
                                )
                            }

                            OutlinedButton(
                                onClick = { obd.resetTrip() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Transparent),
                                border = BorderStroke(1.dp, CardBorder)
                            ) {
                                Text(
                                    text = "Скинути",
                                    color = TextSecondary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.SansSerif
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    unit: String,
    subValue: String? = null
) {
    Surface(
        modifier = modifier,
        color = CardBg,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = label,
                color = TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                fontFamily = FontFamily.SansSerif
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    color = TextPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.SansSerif
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = unit,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.SansSerif,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            if (subValue != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subValue,
                    color = AccentGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.SansSerif
                )
            }
        }
    }
}

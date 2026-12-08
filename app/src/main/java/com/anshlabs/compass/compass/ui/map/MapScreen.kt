/*
 * This file is part of Compass.
 * Copyright (C) 2026 Philipp Bobek <philipp.bobek@mailbox.org>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Compass is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.anshlabs.compass.ui.map

import android.Manifest
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anshlabs.compass.R
import com.anshlabs.compass.ui.NavigateBackButton
import com.anshlabs.compass.ui.compass.ICompassViewModel
import com.anshlabs.compass.util.LocationProviderSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.engine.LocationEngineDefault
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

private const val TAG = "MapScreen"
private const val LOCATION_UPDATE_INTERVAL_MS = 1_000L
private const val LOCATION_UPDATE_DISTANCE_M = 1f
private const val WEATHER_REFRESH_INTERVAL_MS = 10 * 60 * 1000L
private const val WEATHER_TIMEOUT_MS = 5_000
private const val MINI_COMPASS_SIZE_DP = 72
private const val DEFAULT_CENTER_ZOOM = 15.0

/** Free and keyless vector map styles from OpenFreeMap; map data © OpenStreetMap contributors. */
/** Liberty style includes both light & dark schemes; MapLibre picks the right one. */
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/**
 * Shows the user's geographical position on a map, with a small live compass.
 *
 * Location is only tracked while this screen is visible. When the location
 * permission is denied the map still works, just without the position marker.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun MapScreen(compassViewModel: ICompassViewModel, onBackClick: () -> Unit = {}) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.map)) },
                navigationIcon = { NavigateBackButton(onClick = onBackClick) },
            )
        },
    ) { padding ->
        MapContent(
            compassViewModel = compassViewModel,
            modifier = Modifier.padding(padding),
        )
    }
}

/** A centre-on-location button that pans and zooms the map back to the user. */
@Composable
private fun CentreButton(
    map: MapLibreMap?,
    location: Location?,
    fineGranted: Boolean,
    coarseGranted: Boolean,
    onLocationFound: (Location) -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    FloatingActionButton(
        onClick = {
            if (!fineGranted && !coarseGranted) {
                onRequestLocationPermission()
                return@FloatingActionButton
            }
            if (map == null) return@FloatingActionButton
            runCatching {
                val locationComponent = map.locationComponent
                val componentActivated =
                    locationComponent.isLocationComponentActivated && locationComponent.isLocationComponentEnabled
                val componentLocation =
                    if (componentActivated) locationComponent.lastKnownLocation else null
                val targetLocation =
                    location
                        ?: componentLocation
                        ?: findBestLastKnownLocation(context, fineGranted, coarseGranted)?.also(onLocationFound)
                if (targetLocation != null) {
                    if (componentActivated) {
                        locationComponent.forceLocationUpdate(targetLocation)
                        locationComponent.cameraMode = CameraMode.NONE
                    }
                    val targetZoom = maxOf(map.cameraPosition.zoom, DEFAULT_CENTER_ZOOM)
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(
                            LatLng(targetLocation.latitude, targetLocation.longitude),
                            targetZoom,
                        ),
                        object : MapLibreMap.CancelableCallback {
                            override fun onCancel() = Unit

                            override fun onFinish() {
                                if (locationComponent.isLocationComponentActivated &&
                                    locationComponent.isLocationComponentEnabled
                                ) {
                                    locationComponent.cameraMode = CameraMode.TRACKING
                                }
                            }
                        },
                    )
                } else if (componentActivated) {
                    locationComponent.cameraMode = CameraMode.NONE
                    locationComponent.cameraMode = CameraMode.TRACKING
                }
            }.onFailure { error ->
                Log.w(TAG, "Failed to center map on location", error)
            }
        },
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.testTag("centre_map_button"),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_my_location),
            contentDescription = stringResource(R.string.center_map),
        )
    }
}

@Composable
private fun MapContent(compassViewModel: ICompassViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locationPermissions = remember {
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    var fineGranted by remember { mutableStateOf(isPermissionGranted(context, locationPermissions.first())) }
    var coarseGranted by remember { mutableStateOf(isPermissionGranted(context, locationPermissions.last())) }
    var permissionDenied by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf<Location?>(null) }

    val compassReading by compassViewModel.getCompassReadingFlow().collectAsState()
    val weatherEnabled by compassViewModel.getWeatherEnabledFlow().collectAsState()

    // The permission is requested once, when the map is opened, and never in a loop after a denial.
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            fineGranted = grants[locationPermissions.first()] == true
            coarseGranted = grants[locationPermissions.last()] == true
            permissionDenied = !fineGranted && !coarseGranted
        }

    LaunchedEffect(Unit) {
        if (!fineGranted && !coarseGranted) {
            permissionLauncher.launch(locationPermissions)
        }
    }

    if (fineGranted || coarseGranted) {
        LocationUpdatesEffect(
            fineGranted = fineGranted,
            coarseGranted = coarseGranted,
            onLocationChanged = { location = it },
        )
    }

    // Single style URL that declares both light & dark schemes; MapLibre
    // switches automatically based on the system theme.
    val styleUrl = STYLE_URL
    val mapViewHolder = rememberMapViewWithMap()

    Box(modifier = modifier.fillMaxSize()) {
        if (mapViewHolder != null) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { mapViewHolder.mapView })

            MapStyleEffect(mapViewHolder, styleUrl, fineGranted, coarseGranted, location)

            if (permissionDenied) {
                MapNotice(
                    text = stringResource(R.string.map_location_permission_denied),
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            } else if ((fineGranted || coarseGranted) && location == null) {
                MapNotice(
                    text = stringResource(R.string.map_location_unavailable),
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            val currentLocation = location
            if (weatherEnabled && currentLocation != null) {
                WeatherChip(
                    latitude = currentLocation.latitude,
                    longitude = currentLocation.longitude,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            MiniCompass(
                azimuthDegrees = compassReading.azimuth.degrees,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    // Clear MapLibre's bottom-start logo and attribution icon.
                    .padding(start = 16.dp, bottom = 56.dp),
            )
            CentreButton(
                map = mapViewHolder.map,
                location = currentLocation,
                fineGranted = fineGranted,
                coarseGranted = coarseGranted,
                onLocationFound = { location = it },
                onRequestLocationPermission = { permissionLauncher.launch(locationPermissions) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        } else {
            MapNotice(
                text = stringResource(R.string.map_crash_notice),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

private class MapViewHolder(val mapView: MapView) {
    var map by mutableStateOf<MapLibreMap?>(null)
    var loadedStyle by mutableStateOf<Style?>(null)
    var isStarted = false
    var isResumed = false
    var isDestroyed = false
}

@Composable
private fun rememberMapViewWithMap(): MapViewHolder? {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember {
        runCatching {
            MapLibre.getInstance(context)
            MapViewHolder(
                MapView(
                    context,
                    MapLibreMapOptions.createFromAttributes(context)
                        // TextureView renders inside the normal view hierarchy; the
                        // SurfaceView variant can render black inside Compose (One UI).
                        .textureMode(true),
                ).apply {
                    // Must happen before the view is attached to the window, otherwise
                    // the GL surface never starts and the map renders black.
                    onCreate(null)
                },
            )
        }.onFailure { error ->
            Log.e(TAG, "Failed to initialize MapView", error)
        }.getOrNull()
    } ?: return null

    DisposableEffect(holder, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (holder.isDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!holder.isStarted) {
                        holder.mapView.onStart()
                        holder.isStarted = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!holder.isStarted) {
                        holder.mapView.onStart()
                        holder.isStarted = true
                    }
                    if (!holder.isResumed) {
                        holder.mapView.onResume()
                        holder.isResumed = true
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (holder.isResumed) {
                        holder.mapView.onPause()
                        holder.isResumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (holder.isStarted) {
                        holder.mapView.onStop()
                        holder.isStarted = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        holder.mapView.getMapAsync { map ->
            if (!holder.isDestroyed) {
                holder.map = map
            }
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.isDestroyed = true
            runCatching {
                holder.map?.locationComponent?.let { component ->
                    if (component.isLocationComponentActivated) {
                        component.isLocationComponentEnabled = false
                    }
                }
            }
            if (holder.isResumed) {
                runCatching { holder.mapView.onPause() }
                holder.isResumed = false
            }
            if (holder.isStarted) {
                runCatching { holder.mapView.onStop() }
                holder.isStarted = false
            }
            runCatching { holder.mapView.onDestroy() }
        }
    }
    return holder
}

@Composable
private fun MapStyleEffect(
    holder: MapViewHolder,
    styleUrl: String,
    fineGranted: Boolean,
    coarseGranted: Boolean,
    location: Location?,
) {
    val context = LocalContext.current
    val map = holder.map
    val loadedStyle = holder.loadedStyle

    LaunchedEffect(holder, map, styleUrl) {
        if (map == null || holder.isDestroyed) return@LaunchedEffect
        runCatching {
            map.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
                if (!holder.isDestroyed) {
                    holder.loadedStyle = style
                }
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to load map style", error)
        }
    }

    LaunchedEffect(holder, map, loadedStyle, fineGranted, coarseGranted) {
        if (map != null && loadedStyle != null && (fineGranted || coarseGranted) && !holder.isDestroyed) {
            enablePositionPuck(context, map, loadedStyle, location)
        }
    }

    LaunchedEffect(holder, map, loadedStyle, location) {
        if (map != null && loadedStyle != null && location != null && !holder.isDestroyed) {
            runCatching {
                val locationComponent = map.locationComponent
                if (locationComponent.isLocationComponentActivated && locationComponent.isLocationComponentEnabled) {
                    locationComponent.forceLocationUpdate(location)
                }
            }
        }
    }
}

private fun enablePositionPuck(
    context: Context,
    map: MapLibreMap,
    style: Style,
    initialLocation: Location?,
) {
    runCatching {
        val locationComponent = map.locationComponent
        if (!locationComponent.isLocationComponentActivated) {
            locationComponent.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationEngine(LocationEngineDefault.getDefaultLocationEngine(context))
                    .build(),
            )
        }
        locationComponent.isLocationComponentEnabled = true
        initialLocation?.let {
            locationComponent.forceLocationUpdate(it)
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(it.latitude, it.longitude),
                    maxOf(map.cameraPosition.zoom, DEFAULT_CENTER_ZOOM),
                ),
            )
        }
        locationComponent.cameraMode = CameraMode.TRACKING
    }.onFailure { error ->
        Log.w(TAG, "Failed to enable location component", error)
    }
}

private fun findBestLastKnownLocation(
    context: Context,
    fineGranted: Boolean,
    coarseGranted: Boolean,
): Location? {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val enabledProviders = runCatching { locationManager.getProviders(true) }.getOrDefault(emptyList())
    val selectedProviders =
        LocationProviderSelector.select(
            sdkInt = Build.VERSION.SDK_INT,
            fineGranted = fineGranted,
            coarseGranted = coarseGranted,
            enabledProviders = enabledProviders,
        )
    return selectedProviders
        .mapNotNull { provider -> runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() }
        .maxByOrNull { it.elapsedRealtimeNanos }
}

@Composable
private fun LocationUpdatesEffect(
    fineGranted: Boolean,
    coarseGranted: Boolean,
    onLocationChanged: (Location) -> Unit,
) {
    val context = LocalContext.current
    val locationManager = remember { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }

    DisposableEffect(fineGranted, coarseGranted) {
        val enabledProviders: List<String> = runCatching { locationManager.getProviders(true) }.getOrDefault(emptyList())
        val selectedProviders =
            LocationProviderSelector.select(
                sdkInt = Build.VERSION.SDK_INT,
                fineGranted = fineGranted,
                coarseGranted = coarseGranted,
                enabledProviders = enabledProviders,
            )
        selectedProviders
            .mapNotNull { provider -> runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
            ?.let(onLocationChanged)

        val locationListener = LocationListener { fix -> onLocationChanged(fix) }
        selectedProviders.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(
                    provider,
                    LOCATION_UPDATE_INTERVAL_MS,
                    LOCATION_UPDATE_DISTANCE_M,
                    locationListener,
                    Looper.getMainLooper(),
                )
            }
        }
        onDispose { runCatching { locationManager.removeUpdates(locationListener) } }
    }
}

private data class CurrentWeather(
    val temperatureCelsius: Double,
    @DrawableRes val iconRes: Int,
    @StringRes val descriptionRes: Int,
)

/**
 * A very small weather chip, fetched from Open-Meteo (keyless) for the current
 * location. Refreshes at most every 10 minutes or when moving roughly a kilometre.
 */
@Composable
private fun WeatherChip(latitude: Double, longitude: Double, modifier: Modifier = Modifier) {
    // 2 decimal places ≈ 1.1 km; avoids refetching on every GPS fix.
    val roundedLatitude = (latitude * 100).roundToInt() / 100.0
    val roundedLongitude = (longitude * 100).roundToInt() / 100.0
    var weather by remember(roundedLatitude, roundedLongitude) { mutableStateOf<CurrentWeather?>(null) }
    var lastFetchedAtMs by remember { mutableStateOf(0L) }

    LaunchedEffect(roundedLatitude, roundedLongitude) {
        if (System.currentTimeMillis() - lastFetchedAtMs < WEATHER_REFRESH_INTERVAL_MS) return@LaunchedEffect
        lastFetchedAtMs = System.currentTimeMillis()
        weather = withContext(Dispatchers.IO) { fetchWeather(roundedLatitude, roundedLongitude) }
    }

    Surface(
        modifier = modifier.padding(16.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        tonalElevation = 4.dp,
    ) {
        val currentWeather = weather
        if (currentWeather != null) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(currentWeather.iconRes),
                    contentDescription = stringResource(currentWeather.descriptionRes),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.degrees, currentWeather.temperatureCelsius.roundToInt()),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else {
            Text(
                text = stringResource(R.string.map_location_unavailable),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun fetchWeather(latitude: Double, longitude: Double): CurrentWeather? = runCatching {
    val connection =
        URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude&longitude=$longitude&current=temperature_2m,weather_code",
        ).openConnection() as HttpURLConnection
    connection.connectTimeout = WEATHER_TIMEOUT_MS
    connection.readTimeout = WEATHER_TIMEOUT_MS
    val json = connection.inputStream.bufferedReader().use { reader -> reader.readText() }
    val current = JSONObject(json).getJSONObject("current")
    val (iconRes, descriptionRes) = weatherIcon(current.getInt("weather_code"))
    CurrentWeather(
        temperatureCelsius = current.getDouble("temperature_2m"),
        iconRes = iconRes,
        descriptionRes = descriptionRes,
    )
}.getOrNull()

private fun weatherIcon(weatherCode: Int): Pair<Int, Int> =
    when (weatherCode) {
        0 -> R.drawable.ic_weather_sunny to R.string.weather_sunny
        1, 2 -> R.drawable.ic_weather_partly_cloudy to R.string.weather_partly_cloudy
        3 -> R.drawable.ic_weather_cloudy to R.string.weather_cloudy
        45, 48 -> R.drawable.ic_weather_foggy to R.string.weather_foggy
        in 51..67, in 80..82 -> R.drawable.ic_weather_rainy to R.string.weather_rainy
        in 71..77, in 85..86 -> R.drawable.ic_weather_snowy to R.string.weather_snowy
        in 95..99 -> R.drawable.ic_weather_thunderstorm to R.string.weather_thunderstorm
        else -> R.drawable.ic_weather_thermostat to R.string.weather_temperature
    }

/** A small, live compass card: the rose rotates with the heading, north marked red. */
@Composable
private fun MiniCompass(azimuthDegrees: Float, modifier: Modifier = Modifier) {
    // Smooth shortest-path follow so the card glides instead of snapping with sensor jitter.
    val smoothedAzimuth = remember { Animatable(0f) }
    LaunchedEffect(azimuthDegrees) {
        val current = smoothedAzimuth.value
        val shortestDelta = ((azimuthDegrees - current + 540f) % 360f) - 180f
        smoothedAzimuth.animateTo(
            current + shortestDelta,
            animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        )
    }
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val minorTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val northColor = MaterialTheme.colorScheme.error
    val southColor = MaterialTheme.colorScheme.outline

    Surface(
        modifier = modifier.size(MINI_COMPASS_SIZE_DP.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        tonalElevation = 4.dp,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f

            rotate(degrees = -smoothedAzimuth.value, pivot = center) {
                // North (error/red) / south (outline/grey) needle halves.
                drawPath(
                    Path().apply {
                        moveTo(center.x, center.y - radius * 0.62f)
                        lineTo(center.x - radius * 0.13f, center.y)
                        lineTo(center.x + radius * 0.13f, center.y)
                        close()
                    },
                    northColor,
                )
                drawPath(
                    Path().apply {
                        moveTo(center.x, center.y + radius * 0.62f)
                        lineTo(center.x - radius * 0.13f, center.y)
                        lineTo(center.x + radius * 0.13f, center.y)
                        close()
                    },
                    southColor,
                )

                // Ticks every 15 degrees, heavier on the cardinals.
                for (degree in 0 until 360 step 15) {
                    rotate(degrees = degree.toFloat(), pivot = center) {
                        val isCardinal = degree % 90 == 0
                        drawLine(
                            color = if (isCardinal) onSurfaceColor else minorTickColor,
                            start = Offset(center.x, center.y - radius * 0.92f),
                            end = Offset(center.x, center.y - radius * (if (isCardinal) 0.78f else 0.85f)),
                            strokeWidth = if (isCardinal) 2.5f else 1.5f,
                        )
                    }
                }

                // Cardinal letters on the rotating card.
                val textPaint =
                    Paint().apply {
                        isAntiAlias = true
                        color = onSurfaceColor.toArgb()
                        textSize = radius * 0.30f
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.DEFAULT_BOLD
                    }
                val letterRadius = radius * 0.58f
                val letters = listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f)
                letters.forEach { (letter, angle) ->
                    rotate(degrees = angle, pivot = center) {
                        textPaint.color = if (letter == "N") northColor.toArgb() else onSurfaceColor.toArgb()
                        drawContext.canvas.nativeCanvas.drawText(
                            letter,
                            center.x,
                            center.y - letterRadius + textPaint.textSize / 3f,
                            textPaint,
                        )
                    }
                }
            }

            // Fixed top index so the heading can be read off the card.
            drawCircle(color = northColor, radius = 3f, center = Offset(center.x, center.y - radius + 6f))
        }
    }
}

@Composable
private fun MapNotice(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 4.dp,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun isPermissionGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

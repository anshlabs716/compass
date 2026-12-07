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
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.anshlabs.compass.R
import com.anshlabs.compass.ui.NavigateBackButton
import com.anshlabs.compass.util.LocationProviderSelector
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

private const val LOCATION_UPDATE_INTERVAL_MS = 1_000L
private const val LOCATION_UPDATE_DISTANCE_M = 1f
private const val MAP_DEFAULT_ZOOM = 16.0

/**
 * Shows the user's geographical position on an OpenStreetMap based map.
 *
 * Location is only tracked while this screen is visible. When the location
 * permission is denied the map still works, just without the position marker.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun MapScreen(onBackClick: () -> Unit = {}) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.map)) },
                navigationIcon = { NavigateBackButton(onClick = onBackClick) },
            )
        },
    ) { padding ->
        MapContent(
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
private fun MapContent(modifier: Modifier = Modifier) {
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

    val mapView = rememberMapView()

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map -> updatePositionMarker(map, location) },
        )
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
    }
}

@Composable
private fun rememberMapView(): MapView {
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(MAP_DEFAULT_ZOOM)
        }
    }
    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }
    return mapView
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
        val enabledProviders: List<String> = locationManager.getProviders(true)
        val selectedProviders =
            LocationProviderSelector.select(
                sdkInt = Build.VERSION.SDK_INT,
                fineGranted = fineGranted,
                coarseGranted = coarseGranted,
                enabledProviders = enabledProviders,
            )
        val locationListener = LocationListener { fix -> onLocationChanged(fix) }
        selectedProviders.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(
                    provider,
                    LOCATION_UPDATE_INTERVAL_MS,
                    LOCATION_UPDATE_DISTANCE_M,
                    locationListener,
                )
            }
        }
        onDispose { locationManager.removeUpdates(locationListener) }
    }
}

private fun updatePositionMarker(mapView: MapView, location: Location?) {
    val existingMarker = mapView.overlays.filterIsInstance<Marker>().firstOrNull()
    if (location == null) {
        if (existingMarker != null) {
            mapView.overlays.remove(existingMarker)
            mapView.invalidate()
        }
        return
    }

    val geoPoint = GeoPoint(location.latitude, location.longitude)
    val marker =
        existingMarker
            ?: Marker(mapView).also { marker ->
                mapView.overlays.add(marker)
            }
    marker.position = geoPoint
    if (existingMarker == null) {
        mapView.controller.setCenter(geoPoint)
    }
    mapView.invalidate()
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

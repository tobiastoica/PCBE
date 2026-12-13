package com.example.micromobility.ui.components.map

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.model.ScooterStatus
import com.example.micromobility.ui.theme.LocalPalette
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import kotlin.math.roundToInt

private data class MapOverlayColors(
    val emerald: Int,
    val emeraldFill: Int,
    val emeraldStroke: Int,
    val edgeCyan: Int,
    val pauseAmber: Int,
    val violationCoral: Int,
    val white: Int,
    val darkText: Int
)

@Composable
fun OsmMapCanvas(
    userLat: Double,
    userLon: Double,
    searchRadiusMeters: Int,
    scooters: List<Scooter>,
    selectedScooterId: String?,
    reservedScooter: ScooterReservation? = null,
    activeRide: ActiveRideSession? = null,
    onSelectScooter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalPalette.current

    remember(context) {
        OsmMapInitializer.init(context)
        true
    }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 12.0
            maxZoomLevel = 19.5
            controller.setZoom(15.5)
            controller.setCenter(GeoPoint(userLat, userLon))
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    var lastCenteredLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    val colors = remember(palette) {
        MapOverlayColors(
            emerald = palette.emerald.toArgb(),
            emeraldFill = palette.emerald.copy(alpha = 0.08f).toArgb(),
            emeraldStroke = palette.emerald.copy(alpha = 0.65f).toArgb(),
            edgeCyan = palette.edgeCyan.toArgb(),
            pauseAmber = palette.pauseAmber.toArgb(),
            violationCoral = palette.violationCoral.toArgb(),
            white = Color.White.toArgb(),
            darkText = Color(0xFF0B1F2A).toArgb()
        )
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier
            .fillMaxSize()
            .testTag("osm_map_canvas"),
        update = { map ->
            val targetCenter = when {
                activeRide != null -> activeRide.currentLat to activeRide.currentLon
                reservedScooter?.lat != null && reservedScooter.lon != null ->
                    reservedScooter.lat to reservedScooter.lon
                else -> userLat to userLon
            }

            if (lastCenteredLocation != targetCenter) {
                map.controller.animateTo(GeoPoint(targetCenter.first, targetCenter.second))
                lastCenteredLocation = targetCenter
            }

            map.overlays.clear()
            val userPoint = GeoPoint(userLat, userLon)

            when {
                activeRide != null -> addActiveRideOverlays(context, map, activeRide, colors)
                reservedScooter != null -> addReservedScooterOverlays(context, map, reservedScooter, colors)
                else -> addDiscoveryOverlays(
                    context = context,
                    map = map,
                    userPoint = userPoint,
                    searchRadiusMeters = searchRadiusMeters,
                    scooters = scooters,
                    selectedScooterId = selectedScooterId,
                    colors = colors,
                    onSelectScooter = onSelectScooter
                )
            }

            val userMarker = Marker(map).apply {
                position = userPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = OsmMarkerFactory.createDotDrawable(
                    context = context,
                    fillColor = colors.edgeCyan,
                    borderColor = colors.white
                )
                setInfoWindow(null)
            }
            map.overlays.add(userMarker)
            map.invalidate()
        }
    )
}

private fun addActiveRideOverlays(
    context: Context,
    map: MapView,
    activeRide: ActiveRideSession,
    colors: MapOverlayColors
) {
    if (activeRide.routePoints.size >= 2) {
        val routeLine = Polyline(map).apply {
            setPoints(activeRide.routePoints.map { GeoPoint(it.lat, it.lon) })
            outlinePaint.color = colors.edgeCyan
            outlinePaint.strokeWidth = 10f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
        }
        map.overlays.add(routeLine)
    }

    activeRide.routePoints.firstOrNull()?.let { startPt ->
        val startMarker = Marker(map).apply {
            position = GeoPoint(startPt.lat, startPt.lon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = OsmMarkerFactory.createDotDrawable(
                context = context,
                fillColor = colors.emerald,
                borderColor = colors.white
            )
            setInfoWindow(null)
        }
        map.overlays.add(startMarker)
    }

    val isPaused = activeRide.status == ActiveRideStatus.PAUSED
    val activeColor = if (isPaused) colors.pauseAmber else colors.edgeCyan
    val activeLabel = if (isPaused) {
        "PAUSED • ${activeRide.batteryLevel}%"
    } else {
        "${activeRide.speedKmh.roundToInt()} km/h • ${activeRide.batteryLevel}%"
    }

    val activeMarker = Marker(map).apply {
        position = GeoPoint(activeRide.currentLat, activeRide.currentLon)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        icon = OsmMarkerFactory.createPillMarkerDrawable(
            context = context,
            text = activeLabel,
            backgroundColor = activeColor,
            borderColor = colors.white,
            textColor = colors.white
        )
        setInfoWindow(null)
    }
    map.overlays.add(activeMarker)
}

private fun addReservedScooterOverlays(
    context: Context,
    map: MapView,
    reservedScooter: ScooterReservation,
    colors: MapOverlayColors
) {
    if (reservedScooter.lat == null || reservedScooter.lon == null) return
    val reservedMarker = Marker(map).apply {
        position = GeoPoint(reservedScooter.lat, reservedScooter.lon)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        icon = OsmMarkerFactory.createPillMarkerDrawable(
            context = context,
            text = "${reservedScooter.scooterId} • RESERVED",
            backgroundColor = colors.pauseAmber,
            borderColor = colors.white,
            textColor = colors.white
        )
        setInfoWindow(null)
    }
    map.overlays.add(reservedMarker)
}

private fun addDiscoveryOverlays(
    context: Context,
    map: MapView,
    userPoint: GeoPoint,
    searchRadiusMeters: Int,
    scooters: List<Scooter>,
    selectedScooterId: String?,
    colors: MapOverlayColors,
    onSelectScooter: (String) -> Unit
) {
    val radiusCircle = Polygon(map).apply {
        points = Polygon.pointsAsCircle(userPoint, searchRadiusMeters.toDouble())
        fillColor = colors.emeraldFill
        strokeColor = colors.emeraldStroke
        strokeWidth = 4f
        setInfoWindow(null)
    }
    map.overlays.add(radiusCircle)

    scooters.forEach { scooter ->
        val isSelected = scooter.scooterId == selectedScooterId
        val markerColor = when (scooter.status) {
            ScooterStatus.MOVING -> colors.edgeCyan
            ScooterStatus.PAUSED, ScooterStatus.RESERVED -> colors.pauseAmber
            ScooterStatus.LOW_BATTERY -> colors.violationCoral
            else -> colors.emerald
        }
        val label = if (isSelected) {
            "${scooter.scooterId} • ${scooter.batteryLevel}%"
        } else {
            "${scooter.batteryLevel}%"
        }

        val scooterMarker = Marker(map).apply {
            position = GeoPoint(scooter.lat, scooter.lon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = OsmMarkerFactory.createPillMarkerDrawable(
                context = context,
                text = label,
                backgroundColor = if (isSelected) markerColor else colors.white,
                borderColor = if (isSelected) colors.white else markerColor,
                textColor = if (isSelected) colors.white else colors.darkText
            )
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ ->
                onSelectScooter(scooter.scooterId)
                true
            }
        }
        map.overlays.add(scooterMarker)
    }
}
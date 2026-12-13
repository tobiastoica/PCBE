package com.example.micromobility.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.ui.theme.LocalPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HISTORY_TIME_FORMATTER =
    DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.US)

@Composable
fun RideHistoryScreen(
    uiState: RideHistoryUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPalette.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Ride History",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onRefresh, enabled = !uiState.isLoading) {
                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = "Refresh history")
            }
        }

        when {
            uiState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            uiState.errorMessage != null -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = uiState.errorMessage, color = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onRefresh) {
                        Text("Retry")
                    }
                }
            }
            uiState.rides.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No rides logged yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Completed rides persisted in PostgreSQL will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(uiState.rides, key = { it.rideId }) { ride ->
                        RideHistoryCard(
                            ride = ride,
                            paletteEmerald = palette.emerald,
                            paletteCoral = palette.violationCoral
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RideHistoryCard(
    ride: RideHistoryItem,
    paletteEmerald: Color,
    paletteCoral: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${ride.rideId} • ${ride.scooterId}", fontWeight = FontWeight.Bold)
                Text(
                    text = ride.fareCents?.let {
                        String.format(Locale.US, "%.2f EUR", it / 100.0)
                    } ?: "In progress",
                    fontWeight = FontWeight.Bold,
                    color = paletteEmerald
                )
            }

            Text(
                text = "Start: ${formatHistoryTimestamp(ride.startTime)}",
                style = MaterialTheme.typography.bodySmall
            )
            ride.endTime?.let {
                Text(
                    text = "End: ${formatHistoryTimestamp(it)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val compliant = ride.isCompliantParking
            if (compliant != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (compliant) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (compliant) paletteEmerald else paletteCoral,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (compliant) {
                            "Parking compliant"
                        } else {
                            "Violation: ${ride.parkingViolationReason ?: "NON_COMPLIANT"}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (compliant) paletteEmerald else paletteCoral
                    )
                }
            }
        }
    }
}

private fun formatHistoryTimestamp(iso: String): String {
    return runCatching {
        Instant.parse(iso)
            .atZone(ZoneId.systemDefault())
            .format(HISTORY_TIME_FORMATTER)
    }.getOrDefault(iso)
}
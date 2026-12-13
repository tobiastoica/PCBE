package com.example.micromobility.ui.ride

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.ui.theme.LocalPalette
import java.util.Locale

@Composable
fun RideReceiptDialog(
    receipt: RideCompletionReceipt,
    onDoneClick: () -> Unit
) {
    val palette = LocalPalette.current
    val compliant = receipt.parkingCompliance.compliant
    val accent = if (compliant) palette.emerald else palette.violationCoral
    val container = if (compliant) palette.emeraldContainer else palette.violationCoralContainer

    val durationText = "%02d:%02d".format(receipt.durationSeconds / 60L, receipt.durationSeconds % 60L)
    val distanceText = if (receipt.distanceMeters >= 1000L) {
        String.format(Locale.US, "%.2f km", receipt.distanceMeters / 1000.0)
    } else {
        "${receipt.distanceMeters} m"
    }
    val fareText = String.format(Locale.US, "%.2f EUR", receipt.fareCents / 100.0)

    Dialog(onDismissRequest = onDoneClick) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ride_receipt_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (compliant) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(30.dp)
                    )
                    Column {
                        Text(
                            text = "Ride Completed",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                append(receipt.rideId)
                                if (receipt.scooterId.isNotBlank()) {
                                    append(" • ")
                                    append(receipt.scooterId)
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReceiptStat("Duration", durationText, Modifier.weight(1f))
                    ReceiptStat("Distance", distanceText, Modifier.weight(1f))
                    ReceiptStat("Total", fareText, Modifier.weight(1f))
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = container,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (compliant) {
                                    "Parking Compliant"
                                } else {
                                    "Violation: ${receipt.parkingCompliance.violationType}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                            Text(
                                text = "${(receipt.parkingCompliance.confidence * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                        Text(
                            text = receipt.parkingCompliance.reasoning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!compliant) {
                            Text(
                                text = "Includes 5.00 EUR municipal penalty fee.",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                    }
                }

                Button(
                    onClick = onDoneClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("receipt_done_button")
                ) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Back to Map", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ReceiptStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}